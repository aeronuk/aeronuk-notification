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
