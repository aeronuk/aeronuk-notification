# aeronuk-notification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the throwaway Java stub with a real Spring Boot service that consumes `booking.created` and `payment.processed` RabbitMQ events, deduplicates via MongoDB unique index, and logs mock notifications.

**Architecture:** Two `@RabbitListener` consumers delegate to a `NotificationService` that saves a `Notification` document (unique on `eventId`) and calls a static `NotificationMock` logger. Duplicate events are caught via `DuplicateKeyException` and silently acked. No REST API beyond `GET /health`.

**Tech Stack:** Java 21, Spring Boot 3.5.0, Spring AMQP, Spring Data MongoDB, JUnit 5, Testcontainers (`mongo:7`), Maven 3.9.

## Global Constraints

- Java 21; Spring Boot 3.5.0; `spring-boot-starter-parent` as Maven parent
- Package root: `uk.aeronuk.notification`
- MongoDB collection name: `notifications`; `Notification` document has `@Indexed(unique = true)` on `eventId`
- `spring.data.mongodb.auto-index-creation: true` in `application.yml`
- RabbitMQ queues: `notification.booking-created`, `notification.payment-processed` (pre-declared in aeronuk-ops — do NOT declare them in application code)
- `Notification.type` values: `BOOKING_CONFIRMED`, `PAYMENT_SUCCESS`, `PAYMENT_FAILED` (exact strings)
- `BookingCreatedEvent` record fields: `eventId`, `bookingCode`, `flightId`, `seatNumber`, `totalAmount` (BigDecimal), `currency`, `occurredAt`
- `PaymentProcessedEvent` record fields: `eventId`, `paymentId`, `bookingCode`, `amount` (BigDecimal), `currency`, `status` (`"SUCCESS"` or `"FAILED"`), `occurredAt`
- No `Co-Authored-By:` trailers in any commit
- Tests: `@ServiceConnection` pattern via `TestcontainersConfiguration` (same as aeronuk-booking) — no `@DynamicPropertySource`
- OrbStack: `maven-surefire-plugin` must set system property `<api.version>1.41</api.version>`

---

### Task 1: Maven scaffold, Spring Boot application, MongoDB entity/repo, GET /health

**Files:**
- Delete: `src/Main.java` (throwaway stub — not tracked in git, just remove it)
- Create: `pom.xml`
- Create: `.gitignore`
- Create: `src/main/java/uk/aeronuk/notification/NotificationApplication.java`
- Create: `src/main/java/uk/aeronuk/notification/model/Notification.java`
- Create: `src/main/java/uk/aeronuk/notification/repository/NotificationRepository.java`
- Create: `src/main/java/uk/aeronuk/notification/health/HealthController.java`
- Create: `src/main/resources/application.yml`
- Create: `src/test/java/uk/aeronuk/notification/TestcontainersConfiguration.java`
- Create: `src/test/java/uk/aeronuk/notification/AbstractIntegrationTest.java`
- Create: `src/test/java/uk/aeronuk/notification/HealthControllerTest.java`

**Interfaces:**
- Produces:
  - `Notification(String eventId, String type, String bookingCode, Instant sentAt)` constructor + getters (`getType()`, `getBookingCode()`, `getSentAt()`)
  - `NotificationRepository extends MongoRepository<Notification, ObjectId>` — `save()`, `findAll()`, `deleteAll()` are used by Tasks 2 and 3
  - `AbstractIntegrationTest` base class providing inherited `TestRestTemplate restTemplate` and `@MockBean RabbitTemplate`

---

- [ ] **Step 1: Remove the stub source file**

```bash
rm src/Main.java
```

(`src/Main.java` is not committed to git — no `git rm` needed.)

- [ ] **Step 2: Write the failing health test**

Create `src/test/java/uk/aeronuk/notification/HealthControllerTest.java`:

```java
package uk.aeronuk.notification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerTest extends AbstractIntegrationTest {

    @Test
    void healthReturnsOk() {
        var response = restTemplate.getForEntity("/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"ok\"");
    }
}
```

- [ ] **Step 3: Create the test infrastructure**

`TestcontainersConfiguration` spins up `mongo:7` and wires it via `@ServiceConnection` — Spring Boot auto-configures `spring.data.mongodb.uri` from the container, overriding `application.yml`.

Create `src/test/java/uk/aeronuk/notification/TestcontainersConfiguration.java`:

```java
package uk.aeronuk.notification;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.MongoDBContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MongoDBContainer mongo() {
        return new MongoDBContainer("mongo:7");
    }
}
```

`AbstractIntegrationTest` mocks `RabbitTemplate` (prevents AMQP connection attempts) and disables listener containers via inline property so no broker is needed.

Create `src/test/java/uk/aeronuk/notification/AbstractIntegrationTest.java`:

```java
package uk.aeronuk.notification;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.rabbitmq.listener.simple.auto-startup=false"
)
@Import(TestcontainersConfiguration.class)
abstract class AbstractIntegrationTest {

    @MockBean
    RabbitTemplate rabbitTemplate;

    @Autowired
    TestRestTemplate restTemplate;
}
```

- [ ] **Step 4: Create the MongoDB entity and repository**

Create `src/main/java/uk/aeronuk/notification/model/Notification.java`:

```java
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
```

Create `src/main/java/uk/aeronuk/notification/repository/NotificationRepository.java`:

```java
package uk.aeronuk.notification.repository;

import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;
import uk.aeronuk.notification.model.Notification;

public interface NotificationRepository extends MongoRepository<Notification, ObjectId> {}
```

- [ ] **Step 5: Create the health endpoint**

Create `src/main/java/uk/aeronuk/notification/health/HealthController.java`:

```java
package uk.aeronuk.notification.health;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
```

- [ ] **Step 6: Create the application entry point**

Create `src/main/java/uk/aeronuk/notification/NotificationApplication.java`:

```java
package uk.aeronuk.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class NotificationApplication {
    public static void main(String[] args) {
        SpringApplication.run(NotificationApplication.class, args);
    }
}
```

- [ ] **Step 7: Create application.yml**

Create `src/main/resources/application.yml`:

```yaml
spring:
  data:
    mongodb:
      uri: ${MONGODB_URI}
      auto-index-creation: true
  rabbitmq:
    host: ${RABBITMQ_HOST:localhost}
    port: ${RABBITMQ_PORT:5672}
    username: ${RABBITMQ_USER:aeronuk}
    password: ${RABBITMQ_PASSWORD:aeronuk}
server:
  port: 3001
```

- [ ] **Step 8: Create pom.xml**

Create `pom.xml`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0
             https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.5.0</version>
    <relativePath/>
  </parent>

  <groupId>uk.aeronuk</groupId>
  <artifactId>aeronuk-notification</artifactId>
  <version>0.0.1-SNAPSHOT</version>
  <name>aeronuk-notification</name>

  <properties>
    <java.version>21</java.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-amqp</artifactId>
    </dependency>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-data-mongodb</artifactId>
    </dependency>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-test</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-testcontainers</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.testcontainers</groupId>
      <artifactId>mongodb</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.testcontainers</groupId>
      <artifactId>junit-jupiter</artifactId>
      <scope>test</scope>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-surefire-plugin</artifactId>
        <configuration>
          <!-- OrbStack enforces Docker API >= 1.40; Testcontainers defaults to 1.32 -->
          <systemPropertyVariables>
            <api.version>1.41</api.version>
          </systemPropertyVariables>
        </configuration>
      </plugin>
    </plugins>
  </build>
</project>
```

- [ ] **Step 9: Create .gitignore**

Create `.gitignore`:

```
/target/
.env
.DS_Store
.idea/
*.iml
```

- [ ] **Step 10: Run the test to verify it passes**

```bash
mvn test -Dtest=HealthControllerTest -q
```

Expected output:

```
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- [ ] **Step 11: Commit**

```bash
git add pom.xml .gitignore \
  src/main/java/uk/aeronuk/notification/NotificationApplication.java \
  src/main/java/uk/aeronuk/notification/model/Notification.java \
  src/main/java/uk/aeronuk/notification/repository/NotificationRepository.java \
  src/main/java/uk/aeronuk/notification/health/HealthController.java \
  src/main/resources/application.yml \
  src/test/java/uk/aeronuk/notification/TestcontainersConfiguration.java \
  src/test/java/uk/aeronuk/notification/AbstractIntegrationTest.java \
  src/test/java/uk/aeronuk/notification/HealthControllerTest.java
git commit -m "feat: Spring Boot scaffold, MongoDB entity/repo, GET /health"
```

---

### Task 2: Event records, NotificationMock, NotificationService, service tests

**Files:**
- Create: `src/main/java/uk/aeronuk/notification/model/BookingCreatedEvent.java`
- Create: `src/main/java/uk/aeronuk/notification/model/PaymentProcessedEvent.java`
- Create: `src/main/java/uk/aeronuk/notification/mock/NotificationMock.java`
- Create: `src/main/java/uk/aeronuk/notification/service/NotificationService.java`
- Create: `src/test/java/uk/aeronuk/notification/NotificationServiceTest.java`

**Interfaces:**
- Consumes: `Notification`, `NotificationRepository` from Task 1
- Produces:
  - `NotificationService.handleBookingCreated(BookingCreatedEvent event)` — called by `BookingCreatedConsumer` in Task 3
  - `NotificationService.handlePaymentProcessed(PaymentProcessedEvent event)` — called by `PaymentProcessedConsumer` in Task 3

---

- [ ] **Step 1: Write the failing service tests**

Create `src/test/java/uk/aeronuk/notification/NotificationServiceTest.java`:

```java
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
    }

    @Test
    void duplicatePaymentProcessedIsSkipped() {
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-dup", "SUCCESS"));
        notificationService.handlePaymentProcessed(paymentEvent("evt-pay-dup", "SUCCESS"));

        assertThat(notificationRepository.findAll()).hasSize(1);
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

```bash
mvn test -Dtest=NotificationServiceTest -q 2>&1 | grep -E "ERROR|FAIL|BUILD"
```

Expected: `BUILD FAILURE` — `NotificationService`, `BookingCreatedEvent`, `PaymentProcessedEvent` don't exist yet.

- [ ] **Step 3: Create the event records**

Create `src/main/java/uk/aeronuk/notification/model/BookingCreatedEvent.java`:

```java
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
```

Create `src/main/java/uk/aeronuk/notification/model/PaymentProcessedEvent.java`:

```java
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
```

- [ ] **Step 4: Create NotificationMock**

Create `src/main/java/uk/aeronuk/notification/mock/NotificationMock.java`:

```java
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
```

- [ ] **Step 5: Create NotificationService**

Create `src/main/java/uk/aeronuk/notification/service/NotificationService.java`:

```java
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
```

- [ ] **Step 6: Run all tests**

```bash
mvn test -q
```

Expected:

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- [ ] **Step 7: Commit**

```bash
git add \
  src/main/java/uk/aeronuk/notification/model/BookingCreatedEvent.java \
  src/main/java/uk/aeronuk/notification/model/PaymentProcessedEvent.java \
  src/main/java/uk/aeronuk/notification/mock/NotificationMock.java \
  src/main/java/uk/aeronuk/notification/service/NotificationService.java \
  src/test/java/uk/aeronuk/notification/NotificationServiceTest.java
git commit -m "feat: NotificationService with MongoDB dedup and mock sender"
```

---

### Task 3: RabbitMQ consumers, Dockerfile, docker-compose, README

**Files:**
- Create: `src/main/java/uk/aeronuk/notification/consumer/BookingCreatedConsumer.java`
- Create: `src/main/java/uk/aeronuk/notification/consumer/PaymentProcessedConsumer.java`
- Modify: `Dockerfile` (replace entirely — current file is the throwaway stub build)
- Modify: `docker-compose.yml` (add RabbitMQ env vars to the service block)
- Modify: `.env.example` (add RabbitMQ vars)
- Create: `README.md`
- Create: `CLAUDE.md`

**Interfaces:**
- Consumes: `NotificationService.handleBookingCreated(BookingCreatedEvent)`, `NotificationService.handlePaymentProcessed(PaymentProcessedEvent)` from Task 2

---

- [ ] **Step 1: Create the consumers**

Create `src/main/java/uk/aeronuk/notification/consumer/BookingCreatedConsumer.java`:

```java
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
```

Create `src/main/java/uk/aeronuk/notification/consumer/PaymentProcessedConsumer.java`:

```java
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
```

- [ ] **Step 2: Replace Dockerfile**

Replace the entire contents of `Dockerfile` with:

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

- [ ] **Step 3: Update docker-compose.yml**

Replace the `aeronuk-notification` service block only (leave `notification-db`, `volumes`, `networks` sections unchanged):

```yaml
  aeronuk-notification:
    build: .
    container_name: aeronuk-notification
    ports:
      - "3001:3001"
    depends_on:
      - notification-db
    environment:
      MONGODB_URI: mongodb://notification-db:27017/notification
      RABBITMQ_HOST: aeronuk-rabbitmq
      RABBITMQ_PORT: "5672"
      RABBITMQ_USER: aeronuk
      RABBITMQ_PASSWORD: aeronuk
    networks:
      - aeronuk-network
```

- [ ] **Step 4: Update .env.example**

Replace the entire contents of `.env.example` with:

```
# Copy this to .env and adjust as needed
# This file is safe to commit — .env is gitignored

MONGODB_URI=mongodb://localhost:27017/notification
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USER=aeronuk
RABBITMQ_PASSWORD=aeronuk
```

- [ ] **Step 5: Write README.md**

Create `README.md`:

```markdown
# aeronuk-notification

Notification service for the AeroNuk platform. Consumes `booking.created` and
`payment.processed` RabbitMQ events and sends mock email notifications (logged
to stdout). Deduplicates events via MongoDB unique index on `eventId`.

## Stack

Java 21 · Spring Boot 3.5 · Spring AMQP · MongoDB 7 · Maven

## Events consumed

| Queue | Event | Notification sent |
|-------|-------|-------------------|
| `notification.booking-created` | `booking.created` | Booking confirmed |
| `notification.payment-processed` | `payment.processed` (SUCCESS) | Payment succeeded |
| `notification.payment-processed` | `payment.processed` (FAILED) | Payment failed — please retry |

Queues are pre-declared in `aeronuk-ops/rabbitmq/definitions.json`.

## Endpoints

| Route | Response |
|-------|----------|
| `GET /health` | `200 {"status":"ok"}` |

## Running with Docker

```bash
docker compose up --build
```

## Running tests

```bash
mvn test
```

Testcontainers spins up a real `mongo:7` container. Docker must be running.
RabbitMQ is mocked — no broker needed for tests.

## Environment variables

See `.env.example`. When running standalone, point `RABBITMQ_HOST` at a
running broker.
```

- [ ] **Step 6: Write CLAUDE.md**

Create `CLAUDE.md`:

```markdown
# aeronuk-notification — Claude Code guide

Pure event consumer. No REST API beyond `GET /health`.

## Stack

Java 21 · Spring Boot 3.5 · Spring AMQP · Spring Data MongoDB · Maven 3.9

## Key design decisions

- Dedup via `@Indexed(unique = true)` on `Notification.eventId` — `DuplicateKeyException`
  is caught in `NotificationService` and silently skipped (message is auto-acked).
- Queues `notification.booking-created` and `notification.payment-processed` are
  pre-declared in `aeronuk-ops/rabbitmq/definitions.json` — never declare them here.
- `NotificationMock.send()` is a pure log call — no real email/SMS library.
- `@MockBean RabbitTemplate` + `spring.rabbitmq.listener.simple.auto-startup=false`
  in `AbstractIntegrationTest` prevent any AMQP connection in tests.
```

- [ ] **Step 7: Verify all tests still pass**

```bash
mvn test -q
```

Expected:

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- [ ] **Step 8: Commit**

```bash
git add \
  src/main/java/uk/aeronuk/notification/consumer/BookingCreatedConsumer.java \
  src/main/java/uk/aeronuk/notification/consumer/PaymentProcessedConsumer.java \
  Dockerfile docker-compose.yml .env.example README.md CLAUDE.md
git commit -m "feat: RabbitMQ consumers, multi-stage Dockerfile, docker-compose env vars, README"
```
