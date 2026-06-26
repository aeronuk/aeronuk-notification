package uk.aeronuk.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import uk.aeronuk.notification.mock.NotificationMock;
import uk.aeronuk.notification.model.BookingCreatedEvent;
import uk.aeronuk.notification.model.Notification;
import uk.aeronuk.notification.model.PaymentProcessedEvent;
import uk.aeronuk.notification.repository.NotificationRepository;

import java.time.Instant;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository repository;

    public NotificationService(NotificationRepository repository) {
        this.repository = repository;
    }

    public void handleBookingCreated(BookingCreatedEvent event) {
        Notification n = new Notification(event.eventId(), "BOOKING_CONFIRMED",
                event.bookingCode(), Instant.now());
        try {
            repository.save(n);
        } catch (DuplicateKeyException e) {
            log.info("Duplicate booking.created event {}, skipping", event.eventId());
            return;
        }
        NotificationMock.send(n);
    }

    public void handlePaymentProcessed(PaymentProcessedEvent event) {
        String type = "SUCCESS".equals(event.status()) ? "PAYMENT_SUCCESS" : "PAYMENT_FAILED";
        Notification n = new Notification(event.eventId(), type,
                event.bookingCode(), Instant.now());
        try {
            repository.save(n);
        } catch (DuplicateKeyException e) {
            log.info("Duplicate payment.processed event {}, skipping", event.eventId());
            return;
        }
        NotificationMock.send(n);
    }
}
