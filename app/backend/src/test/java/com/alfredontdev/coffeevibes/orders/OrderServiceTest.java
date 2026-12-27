package com.alfredontdev.coffeevibes.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.catalog.CatalogFixtures;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.orders.dto.CreateOrderRequest;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderItemModifier;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.orders.service.OrderMapper;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class OrderServiceTest {

    private static final int USER = 7;

    @Mock OrderRepository orders;
    @Mock ProductRepository products;
    @Mock AddressRepository addresses;
    @Mock UserRepository users;
    @Mock OrderMapper mapper;
    @Mock PaymentRepository payments;

    private OrderService service;
    private Product latte;
    private Product muffin;

    @BeforeEach
    void setUp() {
        service = new OrderService(orders, products, addresses, users, mapper, payments);
        latte = product(1, "Latte", "4.00");
        latte.setHasSizes(true);
        latte.getSizes().add(size(10, latte, "6.00"));
        latte.getModifiers().add(modifier(20, latte, "Avena", "1.50", true));
        latte.getModifiers().add(modifier(21, latte, "Retirado", "1.00", false));
        muffin = product(2, "Muffin", "4.50");
        muffin.getModifiers().add(modifier(30, muffin, "Nutella", "1.00", true));

        Address home = new Address(USER, "Av. Uno", "Lima", "Puerta azul", false);
        home.setId(5);
        lenient().when(addresses.findById(5)).thenReturn(Optional.of(home));
        lenient().when(addresses.findById(6))
                .thenReturn(Optional.of(new Address(USER + 1, "Otra", "Lima", null, false)));
        lenient().when(products.takeStock(anyInt(), anyInt(), any())).thenReturn(1);
    }

    private Product product(int id, String name, String price) {
        Product p = CatalogFixtures.product(null, name, "bebida", price);
        p.setId(id);
        p.setStock(1);
        lenient().when(products.findById(id)).thenReturn(Optional.of(p));
        lenient().when(products.getReferenceById(id)).thenReturn(p);
        return p;
    }

    private static ProductSize size(int id, Product p, String price) {
        ProductSize size = new ProductSize(p, Size.LARGE, new BigDecimal(price));
        size.setId(id);
        return size;
    }

    private static ProductModifier modifier(int id, Product p, String name, String price, boolean active) {
        ProductModifier m = new ProductModifier(p, name, new BigDecimal(price));
        m.setId(id);
        m.setIsActive(active);
        return m;
    }

    private static CreateOrderRequest.Item line(int productId, Integer sizeId, int quantity, int... modifierIds) {
        return new CreateOrderRequest.Item(productId, sizeId, quantity,
                Arrays.stream(modifierIds).mapToObj(CreateOrderRequest.Modifier::new).toList());
    }

    private static CreateOrderRequest local(CreateOrderRequest.Item... items) {
        return new CreateOrderRequest("LOCAL", null, null, List.of(items));
    }

    private Order saved() {
        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orders).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void pricesComeFromTheServer() {
        service.create(USER, new CreateOrderRequest("DELIVERY", 5, "sin azucar", List.of(
                line(1, 10, 2, 20), new CreateOrderRequest.Item(2, null, 1, null))));

        Order order = saved();
        OrderItem first = order.getItems().get(0);
        assertThat(first.getProductName()).isEqualTo("Latte");
        assertThat(first.getSize()).isEqualTo(Size.LARGE);
        assertThat(first.getProductSizeId()).isEqualTo(10);
        assertThat(first.getUnitPrice()).isEqualByComparingTo("6.00");
        assertThat(first.getTotalPrice()).isEqualByComparingTo("15.00");
        assertThat(first.getModifiers()).extracting(OrderItemModifier::getModifierName).containsExactly("Avena");
        assertThat(order.getSubtotal()).isEqualByComparingTo("19.50");
        assertThat(order.getDeliveryFee()).isEqualByComparingTo("5.00");
        assertThat(order.getTotal()).isEqualByComparingTo("24.50");
        assertThat(order.getAddressId()).isEqualTo(5);
        assertThat(order.getDeliveryStreet()).isEqualTo("Av. Uno");
        assertThat(order.getDeliveryCity()).isEqualTo("Lima");
        assertThat(order.getDeliveryReference()).isEqualTo("Puerta azul");
        assertThat(order.getNotes()).isEqualTo("sin azucar");
    }

    @Test
    void linesOfTheSameProductTakeStockOnce() {
        service.create(USER, local(line(1, 10, 2), line(1, 10, 3)));

        verify(products).takeStock(eq(1), eq(5), any());
    }

    @Test
    void hugeQuantitiesDoNotOverflowIntoNegativeStock() {
        service.create(USER, local(line(1, 10, Integer.MAX_VALUE), line(1, 10, Integer.MAX_VALUE)));

        verify(products).takeStock(eq(1), eq(Integer.MAX_VALUE), any());
    }

    @Test
    void insufficientStockIsReported() {
        lenient().when(products.takeStock(anyInt(), anyInt(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.create(USER, local(line(1, 10, 2))))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.code()).isEqualTo("INSUFFICIENT_STOCK"))
                .hasMessage("Stock insuficiente para Latte. Disponible: 1");
        verify(orders, never()).save(any());
    }

    private void assertRejected(CreateOrderRequest request, String message) {
        assertThatThrownBy(() -> service.create(USER, request))
                .isInstanceOf(AppException.class)
                .hasMessage(message);
        verify(orders, never()).save(any());
        verify(products, never()).takeStock(anyInt(), anyInt(), any());
    }

    private static CreateOrderRequest delivery(Integer addressId) {
        return new CreateOrderRequest("DELIVERY", addressId, null, List.of(line(2, null, 1)));
    }

    @Test
    void rejectsDeliveryWithoutAddress() {
        assertRejected(delivery(null), "Direccion requerida para delivery");
    }

    @Test
    void rejectsUnknownAddress() {
        assertRejected(delivery(99), "Direccion no encontrada");
    }

    @Test
    void rejectsSomeoneElsesAddress() {
        assertRejected(delivery(6), "No tienes permiso para usar esta direccion");
    }

    @Test
    void rejectsUnknownProduct() {
        assertRejected(local(line(99, null, 1)), "Producto con id 99 no encontrado");
    }

    @Test
    void rejectsInactiveProduct() {
        muffin.setIsActive(false);
        assertRejected(local(line(2, null, 1)), "Producto con id 2 no encontrado");
    }

    @Test
    void rejectsMissingSize() {
        assertRejected(local(line(1, null, 1)), "Debe seleccionar un tamaño para Latte");
    }

    @Test
    void rejectsSizeOfAnotherProduct() {
        assertRejected(local(line(1, 11, 1)), "Tamaño invalido para Latte");
    }

    @Test
    void rejectsSizeOnAProductWithoutSizes() {
        muffin.getSizes().add(size(12, muffin, "5.00"));
        assertRejected(local(line(2, 12, 1)), "Tamaño invalido para Muffin");
    }

    @Test
    void rejectsModifierOfAnotherProduct() {
        assertRejected(local(line(1, 10, 1, 30)), "Modificador invalido para Latte");
    }

    @Test
    void rejectsInactiveModifier() {
        assertRejected(local(line(1, 10, 1, 21)), "Modificador invalido para Latte");
    }

    @Test
    void rejectsRepeatedModifier() {
        assertRejected(local(line(1, 10, 1, 20, 20)), "Modificador invalido para Latte");
    }

    private Order stored(OrderStatus status) {
        Order order = new Order();
        order.setStatus(status);
        lenient().when(orders.findForUpdateById(1)).thenReturn(Optional.of(order));
        return order;
    }

    @ParameterizedTest
    @CsvSource({"PENDING,PAID", "PENDING,CANCELLED", "PAID,CANCELLED", "PAID,PREPARING", "PAID,DELIVERED", "PREPARING,READY",
            "READY,DELIVERED"})
    void allowsForwardTransitions(OrderStatus from, OrderStatus to) {
        Order order = stored(from);

        service.updateStatus(1, to);

        assertThat(order.getStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({
            "PAID,PAID,No se puede retroceder a un estado anterior",
            "PAID,PENDING,No se puede retroceder a un estado anterior",
            "READY,PREPARING,No se puede retroceder a un estado anterior",
            "PENDING,PREPARING,El pedido debe estar pagado antes de avanzar",
            "PENDING,DELIVERED,El pedido debe estar pagado antes de avanzar",
            "PREPARING,CANCELLED,Solo se puede cancelar un pedido pendiente o pagado",
            "READY,CANCELLED,Solo se puede cancelar un pedido pendiente o pagado",
            "DELIVERED,CANCELLED,Solo se puede cancelar un pedido pendiente o pagado",
            "CANCELLED,PAID,El pedido está cancelado",
            "CANCELLED,CANCELLED,El pedido está cancelado"})
    void rejectsOtherTransitions(OrderStatus from, OrderStatus to, String message) {
        Order order = stored(from);

        assertThatThrownBy(() -> service.updateStatus(1, to))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(message);
        assertThat(order.getStatus()).isEqualTo(from);
        verify(products, never()).returnStock(anyInt(), anyInt(), any());
    }

    @Test
    void expireNeverCancelsAPaidOrder() {
        Order order = stored(OrderStatus.PAID);

        assertThatThrownBy(() -> service.expire(1)).isInstanceOf(BadRequestException.class)
                .hasMessage("El pedido ya no está pendiente");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(products, never()).returnStock(anyInt(), anyInt(), any());
    }

    private void paymentRow(PaymentStatus status, String mpPaymentId) {
        Payment row = new Payment(1, BigDecimal.TEN);
        row.setStatus(status);
        row.setMpPaymentId(mpPaymentId);
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(List.of(row));
    }

    /** The charge may arrive between the expiry job's check and the lock. */
    @ParameterizedTest
    @CsvSource({"APPROVED", "PENDING"})
    void expireNeverCancelsAnOrderWithMoneyOnIt(PaymentStatus status) {
        Order order = stored(OrderStatus.PENDING);
        paymentRow(status, "55");

        assertThatThrownBy(() -> service.expire(1)).isInstanceOf(BadRequestException.class)
                .hasMessage("El pedido tiene un pago aprobado o en revisión");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        verify(products, never()).returnStock(anyInt(), anyInt(), any());
    }

    /** A charge with the wrong amount is APPROVED but leaves the order PENDING. */
    @ParameterizedTest
    @CsvSource({"PENDING,APPROVED,true", "PAID,APPROVED,true", "PENDING,REJECTED,false", "PAID,REJECTED,false"})
    void cancellingAnOrderWarnsAboutTheRefundOnlyIfMoneyWasCharged(OrderStatus from, PaymentStatus status,
                                                                   boolean warns, CapturedOutput output) {
        stored(from);
        paymentRow(status, "55");

        service.updateStatus(1, OrderStatus.CANCELLED);

        assertThat(output.toString()
                .contains("Refund needed: order 1 was cancelled with an approved charge (mpPaymentId: [55])"))
                .isEqualTo(warns);
    }

    @Test
    void expireCancelsAPendingOrderAndReturnsTheStock() {
        Order order = stored(OrderStatus.PENDING);
        paymentRow(PaymentStatus.PENDING, null); // only a preference
        OrderItem item = new OrderItem();
        item.setProduct(latte);
        item.setQuantity(2);
        order.addItem(item);

        service.expire(1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(products).returnStock(eq(1), eq(2), any());
    }

    @Test
    void cancellingReturnsTheStockOncePerProduct() {
        Order order = stored(OrderStatus.PENDING);
        for (int quantity : new int[] {2, 3}) {
            OrderItem item = new OrderItem();
            item.setProduct(latte);
            item.setQuantity(quantity);
            order.addItem(item);
        }

        service.updateStatus(1, OrderStatus.CANCELLED);

        verify(products).returnStock(eq(1), eq(5), any());
    }

    @Test
    void updatingAnUnknownOrderIsNotFound() {
        assertThatThrownBy(() -> service.updateStatus(99, OrderStatus.PAID))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Pedido no encontrado");
    }
}
