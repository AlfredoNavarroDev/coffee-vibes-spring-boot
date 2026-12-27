package com.alfredontdev.coffeevibes.orders.service;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.orders.dto.CreateOrderRequest;
import com.alfredontdev.coffeevibes.orders.dto.OrderResponse;
import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderItemModifier;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    static final BigDecimal DELIVERY_FEE = new BigDecimal("5.00");

    private final OrderRepository orders;
    private final ProductRepository products;
    private final AddressRepository addresses;
    private final UserRepository users;
    private final OrderMapper mapper;
    private final PaymentRepository payments;

    public OrderService(OrderRepository orders, ProductRepository products, AddressRepository addresses,
                        UserRepository users, OrderMapper mapper,
                        PaymentRepository payments) {
        this.orders = orders;
        this.products = products;
        this.addresses = addresses;
        this.users = users;
        this.mapper = mapper;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> list(AuthenticatedUser user) {
        List<Order> found = isCustomer(user)
                ? orders.findByUserIdOrderByCreatedAtDescIdDesc(user.id())
                : orders.findAllByOrderByCreatedAtDescIdDesc();
        Map<Integer, User> owners = users.findAllById(found.stream().map(Order::getUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Integer, List<Payment>> attempts = payments
                .findByOrderIdInOrderByCreatedAtAscIdAsc(found.stream().map(Order::getId).toList())
                .stream().collect(Collectors.groupingBy(Payment::getOrderId));
        return found.stream()
                .map(o -> mapper.detailed(o, owners.get(o.getUserId()),
                        PaymentResponse.current(attempts.getOrDefault(o.getId(), List.of()))))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Integer id, AuthenticatedUser user) {
        Order order = orders.findById(id).orElseThrow(OrderService::notFound);
        if (isCustomer(user) && !order.getUserId().equals(user.id())) {
            throw new ForbiddenException("No tienes permiso para ver este pedido");
        }
        return mapper.detailed(order, users.findById(order.getUserId()).orElseThrow(),
                PaymentResponse.current(payments.findByOrderIdOrderByCreatedAtAscIdAsc(id)));
    }

    @Transactional
    public OrderResponse create(Integer userId, CreateOrderRequest request) {
        users.lockById(userId); // same lock as address writes: the copied address cannot change under us
        Order order = new Order();
        order.setUserId(userId);
        order.setDeliveryType(DeliveryType.valueOf(request.deliveryType()));
        if (order.getDeliveryType() == DeliveryType.DELIVERY) {
            copyAddress(order, request.addressId(), userId);
        }

        List<Line> lines = request.items().stream().map(this::price).toList();
        takeStock(request.items()); // clears the persistence context: build entities only after this

        BigDecimal subtotal = BigDecimal.ZERO;
        for (Line line : lines) {
            OrderItem item = line.toEntity(products.getReferenceById(line.productId()));
            order.addItem(item);
            subtotal = subtotal.add(item.getTotalPrice());
        }
        order.setSubtotal(subtotal);
        order.setDeliveryFee(order.getDeliveryType() == DeliveryType.DELIVERY ? DELIVERY_FEE : BigDecimal.ZERO);
        order.setTotal(subtotal.add(order.getDeliveryFee()));
        order.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes());
        return mapper.created(orders.save(order));
    }

    @Transactional
    public OrderResponse updateStatus(Integer id, OrderStatus next) {
        Order order = orders.findForUpdateById(id).orElseThrow(OrderService::notFound);
        checkTransition(order.getStatus(), next);
        apply(order, next);
        // money may already be charged (PAID, or PENDING with a wrong amount): nothing else would say so
        if (next == OrderStatus.CANCELLED) {
            warnIfRefundNeeded(id);
        }
        orders.flush(); // fire @PreUpdate so the response carries the fresh updatedAt
        return mapper.flat(order);
    }

    /** For the expiry job: an order paid meanwhile must not be cancelled, although an administrator may do it. */
    @Transactional
    public void expire(Integer id) {
        Order order = orders.findForUpdateById(id).orElseThrow(OrderService::notFound);
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BadRequestException("El pedido ya no está pendiente");
        }
        // again under the lock: a charge may have been stored since the job looked
        if (payments.findByOrderIdOrderByCreatedAtAscIdAsc(id).stream().anyMatch(Payment::holdsMoney)) {
            throw new BadRequestException("El pedido tiene un pago aprobado o en revisión");
        }
        apply(order, OrderStatus.CANCELLED);
    }

    private void warnIfRefundNeeded(Integer orderId) {
        List<String> charges = payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                .filter(p -> p.getStatus() == PaymentStatus.APPROVED)
                .map(Payment::getMpPaymentId)
                .toList();
        if (!charges.isEmpty()) {
            log.warn("Refund needed: order {} was cancelled with an approved charge (mpPaymentId: {})",
                    orderId, charges);
        }
    }

    private void apply(Order order, OrderStatus next) {
        order.setStatus(next);
        if (next == OrderStatus.CANCELLED) {
            returnStock(order);
        }
    }

    static NotFoundException notFound() {
        return new NotFoundException("Pedido no encontrado");
    }

    private static boolean isCustomer(AuthenticatedUser user) {
        return "CUSTOMER".equals(user.role());
    }

    private static NotFoundException productNotFound(Integer id) {
        return new NotFoundException("Producto con id " + id + " no encontrado");
    }

    private void copyAddress(Order order, Integer addressId, Integer userId) {
        if (addressId == null) {
            throw new BadRequestException("Direccion requerida para delivery");
        }
        Address address = addresses.findById(addressId)
                .orElseThrow(() -> new NotFoundException("Direccion no encontrada"));
        if (!address.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para usar esta direccion");
        }
        order.setAddressId(addressId);
        order.setDeliveryStreet(address.getStreet());
        order.setDeliveryCity(address.getCity());
        order.setDeliveryReference(address.getReference());
    }

    private static void checkTransition(OrderStatus current, OrderStatus next) {
        String error = null;
        if (current == OrderStatus.CANCELLED) {
            error = "El pedido está cancelado";
        } else if (next == OrderStatus.CANCELLED) {
            if (current != OrderStatus.PENDING && current != OrderStatus.PAID) {
                error = "Solo se puede cancelar un pedido pendiente o pagado";
            }
        } else if (next.ordinal() <= current.ordinal()) {
            error = "No se puede retroceder a un estado anterior";
        } else if (current == OrderStatus.PENDING && next != OrderStatus.PAID) {
            error = "El pedido debe estar pagado antes de avanzar";
        }
        if (error != null) {
            throw new BadRequestException(error);
        }
    }

    private void returnStock(Order order) {
        Map<Integer, Integer> quantities = new TreeMap<>(); // ascending ids, as in takeStock
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        quantities.forEach((productId, quantity) -> products.returnStock(productId, quantity, now));
    }

    /** Validates one requested line and prices it from the catalog. */
    private Line price(CreateOrderRequest.Item item) {
        Product product = products.findById(item.productId()).filter(Product::getIsActive)
                .orElseThrow(() -> productNotFound(item.productId()));
        String name = product.getName();
        if (product.getHasSizes() && item.productSizeId() == null) {
            throw new BadRequestException("Debe seleccionar un tamaño para " + name);
        }
        Size size = null;
        BigDecimal unitPrice = product.getBasePrice();
        if (item.productSizeId() != null) {
            ProductSize chosen = product.getSizes().stream()
                    .filter(s -> product.getHasSizes() && s.getId().equals(item.productSizeId()))
                    .findFirst()
                    .orElseThrow(() -> new BadRequestException("Tamaño invalido para " + name));
            size = chosen.getSize();
            unitPrice = chosen.getPrice();
        }
        List<ProductModifier> chosenModifiers = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        BigDecimal unitWithExtras = unitPrice;
        for (var requested : item.modifiers() == null ? List.<CreateOrderRequest.Modifier>of() : item.modifiers()) {
            ProductModifier modifier = product.getModifiers().stream()
                    .filter(m -> m.getIsActive() && m.getId().equals(requested.modifierId()))
                    .findFirst()
                    .filter(m -> seen.add(m.getId()))
                    .orElseThrow(() -> new BadRequestException("Modificador invalido para " + name));
            chosenModifiers.add(modifier);
            unitWithExtras = unitWithExtras.add(modifier.getExtraPrice());
        }
        return new Line(item.productId(), item.productSizeId(), name, size, item.quantity(), unitPrice,
                unitWithExtras.multiply(BigDecimal.valueOf(item.quantity())), chosenModifiers);
    }

    private void takeStock(List<CreateOrderRequest.Item> items) {
        Map<Integer, Integer> quantities = new TreeMap<>(); // ascending ids: concurrent orders cannot deadlock
        for (var item : items) {
            // saturate: an int overflow would turn the decrement into an increment
            quantities.merge(item.productId(), item.quantity(),
                    (a, b) -> (int) Math.min((long) a + b, Integer.MAX_VALUE));
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        quantities.forEach((id, quantity) -> {
            if (products.takeStock(id, quantity, now) == 0) {
                Product p = products.findById(id).filter(Product::getIsActive)
                        .orElseThrow(() -> productNotFound(id));
                throw new AppException(HttpStatus.BAD_REQUEST, "INSUFFICIENT_STOCK",
                        "Stock insuficiente para " + p.getName() + ". Disponible: " + p.getStock());
            }
        });
    }

    /** A priced line, held as plain values because taking the stock detaches the catalog entities. */
    private record Line(Integer productId, Integer productSizeId, String productName, Size size, int quantity,
                        BigDecimal unitPrice, BigDecimal totalPrice, List<ProductModifier> modifiers) {

        OrderItem toEntity(Product reference) {
            OrderItem item = new OrderItem();
            item.setProduct(reference);
            item.setProductSizeId(productSizeId);
            item.setProductName(productName);
            item.setSize(size);
            item.setQuantity(quantity);
            item.setUnitPrice(unitPrice);
            item.setTotalPrice(totalPrice);
            for (ProductModifier m : modifiers) {
                item.addModifier(new OrderItemModifier(m.getId(), m.getName(), m.getExtraPrice()));
            }
            return item;
        }
    }
}
