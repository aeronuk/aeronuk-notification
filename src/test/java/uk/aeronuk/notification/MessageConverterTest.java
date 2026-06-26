package uk.aeronuk.notification;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import uk.aeronuk.notification.model.BookingCreatedEvent;
import uk.aeronuk.notification.model.PaymentProcessedEvent;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MessageConverterTest extends AbstractIntegrationTest {

    @Autowired
    MessageConverter messageConverter;

    @Test
    void bookingCreatedEventDeserializesIgnoringForeignTypeId() {
        // Simulate a message published by aeronuk-booking (Java): carries __TypeId__ of
        // sender's class, which must be ignored (INFERRED precedence).
        // setInferredArgumentType mirrors what the listener container sets before dispatching.
        String json = """
                {"eventId":"evt-001","bookingCode":"AX3KF7AB","flightId":"f-uuid",
                 "seatNumber":"12A","totalAmount":299.99,"currency":"USD",
                 "occurredAt":"2024-01-15T10:30:00Z"}
                """;
        var props = new MessageProperties();
        props.setContentType("application/json");
        props.setHeader("__TypeId__", "com.aeronuk.booking.messaging.BookingCreatedEvent");
        props.setInferredArgumentType(BookingCreatedEvent.class);
        var message = new org.springframework.amqp.core.Message(json.getBytes(), props);

        var event = (BookingCreatedEvent) messageConverter.fromMessage(message);

        assertThat(event.eventId()).isEqualTo("evt-001");
        assertThat(event.bookingCode()).isEqualTo("AX3KF7AB");
        assertThat(event.totalAmount()).isEqualByComparingTo(new BigDecimal("299.99"));
    }

    @Test
    void paymentProcessedEventDeserializesWithoutTypeIdHeader() {
        // Simulate a message published by aeronuk-payment (Node.js): no __TypeId__ header.
        String json = """
                {"eventId":"evt-002","paymentId":"p-uuid","bookingCode":"AX3KF7AB",
                 "amount":299.99,"currency":"USD","status":"SUCCESS",
                 "occurredAt":"2024-01-15T10:31:00Z"}
                """;
        var props = new MessageProperties();
        props.setContentType("application/json");
        props.setInferredArgumentType(PaymentProcessedEvent.class);
        var message = new org.springframework.amqp.core.Message(json.getBytes(), props);

        var event = (PaymentProcessedEvent) messageConverter.fromMessage(message);

        assertThat(event.eventId()).isEqualTo("evt-002");
        assertThat(event.bookingCode()).isEqualTo("AX3KF7AB");
        assertThat(event.status()).isEqualTo("SUCCESS");
    }
}
