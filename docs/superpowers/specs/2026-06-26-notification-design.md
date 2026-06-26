# aeronuk-notification: real implementation design

## Context

`aeronuk-notification` currently exists only as a throwaway Docker stub (plain
Java built-in HTTP server, no framework) created to prove the full `aeronuk-ops`
stack boots together. This design replaces that stub with a real Spring Boot
service, per the AeroNuk briefing's stack choice (Java 21 + Spring Boot +
MongoDB) and ADR-004 (database-per-service).

This service is fourth in the suggested build order (flight-search → booking →
payment → **notification** → client).

## Versions & tooling

- **Java**: 21
- **Build**: Maven 3.9
- **Framework**: Spring Boot 3.5.x
- **Messaging**: Spring AMQP (RabbitMQ)
- **Database**: Spring Data MongoDB with Testcontainers (`mongo:7`) for tests
- **Testing**: JUnit 5 + `@SpringBootTest` + Testcontainers

## Service role

Pure event consumer — no REST API other than `GET /health`. Consumes two
queues:

| Queue | Exchange | Routing key |
|-------|----------|-------------|
| `notification.booking-created` | `aeronuk.bookings` | `booking.created` |
| `notification.payment-processed` | `aeronuk.payments` | `payment.processed` |

Both queues are pre-declared in `aeronuk-ops/rabbitmq/definitions.json` — no
Spring AMQP queue declaration code needed.

On receipt, the service:
1. Attempts to save a `Notification` document to MongoDB (unique index on `eventId`)
2. If `DuplicateKeyException` → silently ack and skip (idempotent delivery)
3. If new → log a mock notification to stdout

## Data model

One MongoDB collection: `notifications`.

```java
@Document(collection = "notifications")
public class Notification {
    @Id
    private ObjectId id;

    @Indexed(unique = true)
    private String eventId;

    private String type;        // see values below
    private String bookingCode;
    private Instant sentAt;
}
```

`type` values:
- `BOOKING_CONFIRMED` — from `booking.created`
- `PAYMENT_SUCCESS` — from `payment.processed` where `status = "SUCCESS"`
- `PAYMENT_FAILED` — from `payment.processed` where `status = "FAILED"`

No TTL index — records are retained permanently (useful for portfolio demo).

## Event contracts consumed

`booking.created` (from exchange `aeronuk.bookings`):

```json
{
  "eventId": "uuid",
  "bookingCode": "AX3KF7AB",
  "flightId": "uuid",
  "seatNumber": "12A",
  "totalAmount": 299.99,
  "currency": "USD",
  "occurredAt": "2024-01-15T10:30:00Z"
}
```

`payment.processed` (from exchange `aeronuk.payments`):

```json
{
  "eventId": "uuid",
  "paymentId": "uuid",
  "bookingCode": "AX3KF7AB",
  "amount": 299.99,
  "currency": "USD",
  "status": "SUCCESS | FAILED",
  "occurredAt": "2024-01-15T10:31:00Z"
}
```

Mapped to Java records:

```java
public record BookingCreatedEvent(
    String eventId, String bookingCode, String flightId,
    String seatNumber, BigDecimal totalAmount, String currency, String occurredAt) {}

public record PaymentProcessedEvent(
    String eventId, String paymentId, String bookingCode,
    BigDecimal amount, String currency, String status, String occurredAt) {}
```

## Package structure

```
src/main/java/uk/aeronuk/notification/
  consumer/
    BookingCreatedConsumer.java     ← @RabbitListener on notification.booking-created
    PaymentProcessedConsumer.java   ← @RabbitListener on notification.payment-processed
  service/
    NotificationService.java        ← dedup + persist + mock send
  mock/
    NotificationMock.java           ← static log-only sender
  model/
    Notification.java               ← MongoDB @Document
    BookingCreatedEvent.java        ← record, maps incoming JSON
    PaymentProcessedEvent.java      ← record, maps incoming JSON
  repository/
    NotificationRepository.java     ← Spring Data MongoDB
  health/
    HealthController.java
  NotificationApplication.java
```

## Component behaviour

### BookingCreatedConsumer

```java
@Component
public class BookingCreatedConsumer {
    @RabbitListener(queues = "notification.booking-created")
    public void handle(BookingCreatedEvent event) {
        notificationService.handleBookingCreated(event);
    }
}
```

### PaymentProcessedConsumer

```java
@Component
public class PaymentProcessedConsumer {
    @RabbitListener(queues = "notification.payment-processed")
    public void handle(PaymentProcessedEvent event) {
        notificationService.handlePaymentProcessed(event);
    }
}
```

### NotificationService

```java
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
```

### NotificationMock

```java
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
```

### HealthController

```java
@RestController
public class HealthController {
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
```

## Configuration

`src/main/resources/application.yml`:

```yaml
spring:
  data:
    mongodb:
      uri: ${MONGODB_URI}
  rabbitmq:
    host: ${RABBITMQ_HOST:localhost}
    port: ${RABBITMQ_PORT:5672}
    username: ${RABBITMQ_USER:aeronuk}
    password: ${RABBITMQ_PASSWORD:aeronuk}
  jackson:
    naming-strategy: com.fasterxml.jackson.databind.PropertyNamingStrategies$LowerCamelCaseStrategy
server:
  port: 3001
```

`src/test/resources/application-test.yml`:

```yaml
spring:
  rabbitmq:
    listener:
      simple:
        auto-startup: false
```

This disables `@RabbitListener` containers in tests — no broker needed.
MongoDB URI is injected dynamically via `@DynamicPropertySource` from Testcontainers.

## Testing

Six tests, all calling `NotificationService` directly (no RabbitMQ):

| Test | Scenario |
|------|----------|
| `booking.created` | Notification saved with type `BOOKING_CONFIRMED` |
| Duplicate `booking.created` | Second call skipped; only one document in DB |
| `payment.processed` status `SUCCESS` | Saved with type `PAYMENT_SUCCESS` |
| `payment.processed` status `FAILED` | Saved with type `PAYMENT_FAILED` |
| Duplicate `payment.processed` | Second call skipped; only one document |
| `GET /health` | `200 {"status":"ok"}` |

Test class setup:

```java
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class NotificationServiceTest {

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", mongo::getConnectionString);
    }

    @Autowired NotificationService notificationService;
    @Autowired NotificationRepository notificationRepository;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
    }
}
```

## Docker

Multi-stage Dockerfile:

```dockerfile
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -q
COPY src ./src
RUN mvn package -DskipTests -q

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 3001
ENTRYPOINT ["java", "-jar", "app.jar"]
```

`docker-compose.yml` additions to the `aeronuk-notification` service:

```yaml
environment:
  MONGODB_URI: mongodb://notification-db:27017/notification
  RABBITMQ_HOST: aeronuk-rabbitmq
  RABBITMQ_PORT: 5672
  RABBITMQ_USER: aeronuk
  RABBITMQ_PASSWORD: aeronuk
```

## Out of scope (explicitly deferred)

- Real email/SMS delivery (JavaMail, Twilio, etc.)
- Notification preferences or opt-out
- Retry / dead-letter queue handling
- JWT validation (ADR-003 defers to a future auth service)
- REST API for querying notification history
