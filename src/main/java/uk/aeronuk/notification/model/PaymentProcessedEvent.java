package uk.aeronuk.notification.model;

import java.math.BigDecimal;

public record PaymentProcessedEvent(
    String eventId,
    String paymentId,
    String bookingCode,
    BigDecimal amount,
    String currency,
    String status,
    String occurredAt
) {}
