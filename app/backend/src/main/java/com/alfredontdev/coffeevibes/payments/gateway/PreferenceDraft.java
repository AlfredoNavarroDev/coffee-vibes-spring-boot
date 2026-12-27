package com.alfredontdev.coffeevibes.payments.gateway;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PreferenceDraft(Integer orderId, List<Line> lines, Instant expiresAt, String returnUrl) {

    public record Line(String title, int quantity, BigDecimal unitPrice) {}
}
