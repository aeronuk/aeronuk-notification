package uk.aeronuk.notification.model;

import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "notifications")
public class Notification {

    @Id
    private ObjectId id;

    @Indexed(unique = true)
    private String eventId;

    private String type;
    private String bookingCode;
    private Instant sentAt;

    public Notification() {}

    public Notification(String eventId, String type, String bookingCode, Instant sentAt) {
        this.eventId = eventId;
        this.type = type;
        this.bookingCode = bookingCode;
        this.sentAt = sentAt;
    }

    public String getEventId() { return eventId; }
    public String getType() { return type; }
    public String getBookingCode() { return bookingCode; }
    public Instant getSentAt() { return sentAt; }
}
