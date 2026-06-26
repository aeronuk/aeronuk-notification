package uk.aeronuk.notification.consumer;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import uk.aeronuk.notification.model.BookingCreatedEvent;
import uk.aeronuk.notification.service.NotificationService;

@Component
public class BookingCreatedConsumer {

    private final NotificationService notificationService;

    public BookingCreatedConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = "notification.booking-created")
    public void handle(BookingCreatedEvent event) {
        notificationService.handleBookingCreated(event);
    }
}
