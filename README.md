# Real-Time Operations Platform

Working prototype for the **Appscrip — Forward Deployed Engineer Assignment**.

A Java 21 / Spring Boot 3 platform for real-time fleet event ingestion, configurable rules & incident management, transactional notification delivery, operational observability, and a live operations dashboard — paired with a standalone Java device simulator demonstrating offline buffering and reconnect burst replay.

## Project Structure

```text
.
├── pom.xml                               # Parent Maven multi-module POM (Java 21, Spring Boot 3.3.5)
├── Dockerfile                            # Multi-stage build for ops-platform & device-simulator
├── docker-compose.yml                    # PostgreSQL + ops-platform + optional simulator
├── docs/
│   ├── ARCHITECTURE.md                   # Diagrams, design decisions, failure matrix, trade-offs
│   └── DEPLOYMENT.md                     # Production topology, monitoring, scaling & DR notes
├── ops-platform/                         # Central platform (REST API + SSE + live dashboard UI)
│   └── src/
│       ├── main/java/com/appscrip/ops/
│       │   ├── config/                   # Properties, async worker pool, CORS
│       │   ├── domain/                   # Enums & JPA entities (Device, DeviceEvent, Rule, Incident, ...)
│       │   ├── repository/               # Spring Data JPA repositories
│       │   ├── dto/                      # Java 21 record request/response DTOs
│       │   ├── service/                  # Ingestion, processing, rules, incidents, outbox, SSE, stats
│       │   ├── resilience/               # Token-bucket rate limiter, bounded dispatcher, startup recovery
│       │   ├── scheduler/                # Heartbeat monitor, recovery sweeper, outbox dispatcher
│       │   ├── health/                   # Custom Actuator HealthIndicator
│       │   ├── bootstrap/                # Seeds default rules & sample devices
│       │   ├── exception/                # Global structured error handling
│       │   └── controller/               # REST & SSE controllers
│       ├── main/resources/
│       │   ├── application.yml           # Default local H2 file-backed config
│       │   ├── application-postgres.yml  # PostgreSQL profile
│       │   ├── logback-spring.xml        # Structured logs with MDC correlation IDs
│       │   └── static/                   # Live Operations Dashboard (no npm build required)
│       └── test/                         # Unit, MockMvc slice & full SpringBootTest integration tests
└── device-simulator/                     # Lightweight standalone Java 21 device simulator
    └── src/
        ├── main/java/com/appscrip/simulator/
        │   ├── DeviceSimulatorApplication.java
        │   ├── SimulatorConfig.java
        │   ├── BufferedEventStore.java   # Append-only local JSONL ring buffer
        │   ├── PlatformHttpClient.java   # JDK HttpClient wrapper
        │   └── SimulatedDevice.java      # Offline window, replay burst, duplicates, spikes
        └── test/java/com/appscrip/simulator/
            └── BufferedEventStoreTest.java
```

## Quick Start

### Option 1: Docker Compose (Recommended — zero local JDK/Maven needed)

```bash
# Start PostgreSQL + Central Platform
docker compose up --build -d

# Or include the simulated fleet of 4 devices
docker compose --profile simulator up --build -d
```

Open the live dashboard at: **http://localhost:8080**

### Option 2: Run Locally with Maven (Requires JDK 21 + Maven 3.9+)

```bash
# Build and run all unit + integration tests
mvn clean test

# Start the central platform (uses local file-backed H2 at ./data/opsplatform)
mvn -pl ops-platform spring-boot:run
```

In a second terminal, start the standalone Java device simulator:

```bash
mvn -pl device-simulator package -DskipTests
java -jar device-simulator/target/device-simulator-1.0.0.jar
```

Optional simulator environment variables:

- `PLATFORM_BASE_URL` (default `http://localhost:8080`)
- `SIM_DEVICE_COUNT` (default `4`)
- `SIM_INTERVAL_MS` (default `3000`)
- `SIM_OUTAGE_EVERY_TICKS` (default `10`)
- `SIM_OUTAGE_TICKS` (default `4`)
- `SIM_SPIKE_EVERY_TICKS` (default `7`)
- `SIM_MAX_TICKS` (default `0` = run continuously)

## Running Tests

```bash
# Run all tests across both modules
mvn test

# Run only ops-platform tests
mvn -pl ops-platform test

# Run only device-simulator tests
mvn -pl device-simulator test
```

### What the Tests Cover

| Test Class                          | Scenarios Verified                                                                                                                                                                          |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `IngestionServiceTest`              | Valid ingest, out-of-order & delayed tagging, duplicate idempotency, concurrent DB unique-constraint catch, mixed batch (valid + duplicate + malformed), 429 rate limiting                  |
| `RuleEngineServiceTest`             | Threshold match/non-match/missing field, simulated failure hook, evaluation audit log entries                                                                                               |
| `IncidentServiceTest`               | Incident creation + outbox enqueue, active-incident deduplication, post-resolve cooldown suppression, `OPEN → ACKNOWLEDGED → RESOLVED` transitions & invalid state guard                    |
| `EventProcessingServiceTest`        | Success marking, transient failure retry w/ backoff, dead-lettering after max retries, stuck `PROCESSING` recovery                                                                          |
| `NotificationOutboxServiceTest`     | Transactional enqueue, external outage retry w/ backoff, dead-lettering, manual retry reset                                                                                                 |
| `DeviceServiceTest`                 | Out-of-order `lastEventAt` / `lastSequenceNumber` protection, `OFFLINE → ONLINE` reconnect logging                                                                                          |
| `IngestionRateLimiterTest`          | Burst limit, rejection counting, token refill over time, atomic batch check                                                                                                                 |
| `HeartbeatMonitorSchedulerTest`     | Silent device marked `OFFLINE`, `HEARTBEAT_TIMEOUT` incident creation & audit logging                                                                                                       |
| `EventControllerTest`               | MockMvc contract checks for `202 Accepted`, `200 OK` (duplicate), `400 Bad Request` (validation & malformed JSON), `429 Too Many Requests` + `Retry-After`                                  |
| `OperationsPlatformIntegrationTest` | End-to-end `@SpringBootTest` flows: threshold → deduped incident → ack/resolve, notification outage → recovery, batch replay (out-of-order + duplicate + malformed), startup recovery reset |
| `BufferedEventStoreTest`            | Offline JSONL buffer append, FIFO read order, ring-buffer max-capacity eviction, clear                                                                                                      |

## Key API Endpoints

| Method & Path                                         | Purpose                                                                                  |
| ----------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| `POST /api/v1/events`                                 | Ingest single event (`202` accepted, `200` duplicate, `400` invalid, `429` rate-limited) |
| `POST /api/v1/events/batch`                           | Ingest buffered reconnect burst (per-item accept/duplicate/reject result)                |
| `GET /api/v1/events?deviceId=&type=&limit=50`         | Recent events ordered by `occurredAt`                                                    |
| `GET /api/v1/devices`, `POST /api/v1/devices`         | List or register fleet devices                                                           |
| `GET/POST/PUT/DELETE /api/v1/rules`                   | Manage rules (`THRESHOLD`, `EVENT_TYPE`, `HEARTBEAT_TIMEOUT`)                            |
| `PATCH /api/v1/rules/{id}/enabled?enabled=`           | Toggle rule on/off                                                                       |
| `GET /api/v1/incidents`, `GET /api/v1/incidents/{id}` | List incidents or inspect associated events & notifications                              |
| `POST /api/v1/incidents/{id}/acknowledge`             | Transition `OPEN → ACKNOWLEDGED`                                                         |
| `POST /api/v1/incidents/{id}/resolve`                 | Transition `OPEN/ACKNOWLEDGED → RESOLVED`                                                |
| `GET /api/v1/evaluations`                             | Rule evaluation audit log (why an incident was or was not created)                       |
| `GET /api/v1/notifications`                           | Notification outbox delivery log                                                         |
| `POST /api/v1/notifications/{id}/retry`               | Manually retry a failed/dead-letter notification                                         |
| `POST /api/v1/notifications/simulate-outage?enabled=` | Toggle simulated external notification outage                                            |
| `GET /api/v1/stats`, `GET /api/v1/activity`           | Live KPIs & audit trail                                                                  |
| `GET /api/v1/stream`                                  | Server-Sent Events (SSE) real-time dashboard feed                                        |
| `GET /api/v1/health`, `GET /actuator/health`          | Health status (`UP` / `DEGRADED`) with queue & DLQ metrics                               |

### Sample `curl` Smoke Test

```bash
# Send an abnormal reading (triggers default "High Temperature Alert" rule)
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "demo-001",
    "deviceId": "dev-blr-01",
    "type": "TEMPERATURE_READING",
    "timestamp": "2026-12-19T12:00:00Z",
    "sequenceNumber": 1,
    "payload": { "temperature": 88.4, "humidity": 54 }
  }'

# Resend the exact same event -> returns 200 OK with status="DUPLICATE"
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "demo-001",
    "deviceId": "dev-blr-01",
    "type": "TEMPERATURE_READING",
    "timestamp": "2026-12-19T12:00:00Z",
    "sequenceNumber": 1,
    "payload": { "temperature": 88.4, "humidity": 54 }
  }'
```

## Demo Walkthrough on the Dashboard

1. Open **http://localhost:8080** — you will see 4 seeded devices and 3 active rules.
2. Click **+ Send Test Event** (top right) and submit a `TEMPERATURE_READING` with `88.5°C` — watch the event appear live via SSE and open an incident without refreshing.
3. Open the **Incidents** tab, click **Inspect** to view associated events & notification delivery, then **Ack** and **Resolve**.
4. Open the **Rule Investigation** tab to inspect exact evaluation outcomes (`CREATED_INCIDENT`, `DEDUPLICATED`, `CONDITION_NOT_MET`, `SKIPPED_COOLDOWN`).
5. Open the **Notifications Outbox** tab, click **Simulate Outage**, trigger a `CRITICAL_ERROR` test event, observe retries with backoff without losing the alert, then click **Restore Provider** + **Retry**.
6. Send a test event with **Simulate downstream processing failure** checked to observe retry → `DEAD_LETTER` visibility in the KPI cards and `/api/v1/health` (`DEGRADED`).

## Further Reading

- [Architecture Notes & Diagrams](docs/ARCHITECTURE.md)
- [Deployment, Monitoring & Scaling Notes](docs/DEPLOYMENT.md)
