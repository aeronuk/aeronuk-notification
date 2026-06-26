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
