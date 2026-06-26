package uk.aeronuk.notification.mock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.aeronuk.notification.model.Notification;

public class NotificationMock {

    private static final Logger log = LoggerFactory.getLogger(NotificationMock.class);

    public static void send(Notification n) {
        switch (n.getType()) {
            case "BOOKING_CONFIRMED" ->
                log.info("[MOCK EMAIL] Booking confirmed for {}", n.getBookingCode());
            case "PAYMENT_SUCCESS" ->
                log.info("[MOCK EMAIL] Payment succeeded for {}", n.getBookingCode());
            case "PAYMENT_FAILED" ->
                log.info("[MOCK EMAIL] Payment failed for {} — please retry", n.getBookingCode());
        }
    }
}
