# HealthConnect — Healthcare Appointment Booking API

![HealthConnect API architecture](docs/project-overview.svg)

A Spring Boot REST API for healthcare appointments with JWT authentication, role-based access, doctor scheduling, and patient booking.

## Stack
Java 17, Spring Boot 3.3, Spring Security, Spring Data JPA, PostgreSQL, Apache Kafka (Spring for Apache Kafka), Docker / Docker Compose, Lombok, JUnit 5 and Mockito.

## Features
- Register and authenticate patients and doctors.
- Issue JWT bearer tokens and enforce role permissions.
- Manage recurring doctor availability in 30-minute slots.
- Prevent duplicate reservations and enforce patient age requirements.
- Allow assigned doctors to confirm or reject appointments.
- Restrict cancellation to authorized users.
- Publish appointment events (requested, confirmed, rejected, cancelled) to Kafka for asynchronous notifications.
- Run the whole stack (API, PostgreSQL, Kafka) with one `docker compose up`.
- Run automated tests and a Docker image build with GitHub Actions.

## Environment configuration
Provide `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` and a strong random `JWT_SECRET`. Do not commit secrets to Git.

```bash
export DB_URL=jdbc:postgresql://localhost:5432/healthconnect
export DB_USERNAME=postgres
export DB_PASSWORD=your-local-password
export JWT_SECRET=replace-with-a-long-random-secret-at-least-32-bytes
bash ./mvnw verify
bash ./mvnw spring-boot:run
```

Windows: use `mvnw.cmd` and configure environment variables in your shell.

## Run with Docker
```bash
cp .env.example .env        # then set DB_PASSWORD and JWT_SECRET
docker compose up --build
```
The API is available at `http://localhost:8080` (Swagger UI at `/swagger-ui.html`). Compose starts three containers:

| Service | Image | Purpose |
| --- | --- | --- |
| `app` | built from `Dockerfile` (multi-stage, non-root JRE image) | Booking API |
| `postgres` | `postgres:16-alpine` | Persistent storage |
| `kafka` | `apache/kafka:3.8.0` (KRaft, no ZooKeeper) | Event streaming |

## Event-driven notifications (Kafka)
Every booking and status change emits an `AppointmentEvent` to the `appointment-events` topic:

1. `AppointmentService` raises a Spring application event inside the booking transaction.
2. `AppointmentEventKafkaPublisher` forwards it to Kafka **only after the transaction commits** (`@TransactionalEventListener(AFTER_COMMIT)`), so consumers never see a booking that was rolled back.
3. Records are keyed by appointment id, so all events for one appointment stay in order on the same partition.
4. `AppointmentNotificationListener` (consumer group `notification-service`) reacts independently of the API; it logs the notification and is the place to plug in e-mail or SMS.

Kafka is switched off by default (`KAFKA_ENABLED=false`) so the API and the test suite run without a broker; Docker Compose switches it on. To watch the events:
```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic appointment-events --from-beginning
```

## API overview
| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/api/auth/register` | Register patient or doctor |
| POST | `/api/auth/login` | Get JWT token |
| GET | `/api/doctors` | List doctors |
| POST | `/api/availability` | Set doctor hours |
| GET | `/api/availability/{doctorId}/slots?date=YYYY-MM-DD` | Available slots |
| POST | `/api/appointments` | Book appointment |
| PATCH | `/api/appointments/{id}/confirm` | Confirm |
| PATCH | `/api/appointments/{id}/reject` | Reject |
| PATCH | `/api/appointments/{id}/cancel` | Cancel |

## Testing
`./mvnw verify` runs the full suite on every push via GitHub Actions:

- **Unit tests** (JUnit 5 + Mockito) for booking rules, status transitions, slot generation, registration and JWT handling.
- **Messaging tests** that check events are published after booking and cancellation, skipped for rejected requests, keyed by appointment id, and survive the Kafka JSON round trip.
- **Integration tests** (`@SpringBootTest` + MockMvc + H2) that drive the real security filter chain end to end: register → login → set availability → book → confirm/cancel, plus 401/403 and validation cases.

## Security
Secrets are read only from environment variables; nothing sensitive is stored in the repository. This is a portfolio project and is not intended for real patient data.
