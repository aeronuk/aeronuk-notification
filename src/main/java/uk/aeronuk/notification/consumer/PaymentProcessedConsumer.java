package uk.aeronuk.notification.consumer;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import uk.aeronuk.notification.model.PaymentProcessedEvent;
import uk.aeronuk.notification.service.NotificationService;

@Component
public class PaymentProcessedConsumer {

    private final NotificationService notificationService;

    public PaymentProcessedConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = "notification.payment-processed")
    public void handle(PaymentProcessedEvent event) {
        notificationService.handlePaymentProcessed(event);
    }
}
