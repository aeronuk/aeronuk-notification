package uk.aeronuk.notification.model;

import java.math.BigDecimal;

public record BookingCreatedEvent(
    String eventId,
    String bookingCode,
    String flightId,
    String seatNumber,
    BigDecimal totalAmount,
    String currency,
    String occurredAt
) {}
