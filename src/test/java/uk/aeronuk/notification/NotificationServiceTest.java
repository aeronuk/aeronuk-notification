package uk.aeronuk.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import uk.aeronuk.notification.model.BookingCreatedEvent;
import uk.aeronuk.notification.model.Notification;
import uk.aeronuk.notification.model.PaymentProcessedEvent;
import uk.aeronuk.notification.repository.NotificationRepository;
import uk.aeronuk.notification.service.NotificationService;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationServiceTest extends AbstractIntegrationTest {

    @Autowired
    NotificationService notificationService;

    @Autowired
    NotificationRepository notificationRepository;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
    }

    private BookingCreatedEvent bookingEvent(String eventId) {
        return new BookingCreatedEvent(eventId, "AX3KF7AB",
                UUID.randomUUID().toString(), "12A",
                new BigDecimal("299.99"), "USD", "2024-01-15T10:30:00Z");
    }

    private PaymentProcessedEvent paymentEvent(String eventId, String status) {
        return new PaymentProcessedEvent(eventId, UUID.randomUUID().toString(),
                "AX3KF7AB", new BigDecimal("299.99"), "USD", status,
                "2024-01-15T10:31:00Z");
    }

    @Test
    void bookingCreatedSavesNotification() {
        notificationService.handleBookingCreated(bookingEvent("evt-booking-1"));

        List<Notification> all = notificationRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getType()).isEqualTo("BOOKING_CONFIRMED");
        assertThat(all.get(0).getBookingCode()).isEqualTo("AX3KF7AB");
    }

    @Test
    void duplicateBookingCreatedIsSkipped() {
        notificationService.handleBookingCreated(bookingEvent("evt-booking-dup"));
        notificationService.handleBookingCreated(bookingEvent("evt-booking-dup"));

        assertThat(notificationRepository.findAll()).hasSize(1);
    }

    @Test
    void paymentSuccessSavesPaymentSuccessNotification() {
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-success", "SUCCESS"));

        List<Notification> all = notificationRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getType()).isEqualTo("PAYMENT_SUCCESS");
        assertThat(all.get(0).getBookingCode()).isEqualTo("AX3KF7AB");
    }

    @Test
    void paymentFailedSavesPaymentFailedNotification() {
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-fail", "FAILED"));

        List<Notification> all = notificationRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getType()).isEqualTo("PAYMENT_FAILED");
        assertThat(all.get(0).getBookingCode()).isEqualTo("AX3KF7AB");
    }

    @Test
    void duplicatePaymentProcessedIsSkipped() {
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-dup", "SUCCESS"));
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-dup", "SUCCESS"));

        assertThat(notificationRepository.findAll()).hasSize(1);
    }
}
