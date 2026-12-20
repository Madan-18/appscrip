# Architecture Notes — Real-Time Operations Platform

## 1. High-Level Architecture

```mermaid
flowchart LR
    subgraph Edge["Field Devices & Simulator"]
        D1["Simulated Device(s)"]
        BUF["Offline JSONL Buffer\n(BufferedEventStore)"]
        D1 -->|on disconnect / 429| BUF
        BUF -->|on reconnect batch replay| ING
    end

    subgraph Platform["Central Platform (ops-platform — Spring Boot 3 / Java 21)"]
        ING["Ingestion API\nPOST /api/v1/events\nPOST /api/v1/events/batch"]
        RL["Token-Bucket\nRate Limiter"]
        SVC["IngestionService\n(Validation + Idempotency)"]
        DB[("Durable DB\nH2 File (local)\nPostgreSQL (prod)")]
        DISP["Bounded Queue\nEventProcessingDispatcher"]
        WORK["Worker Pool\nEventProcessingService"]
        RULE["RuleEngineService\n+ RuleEvaluation Audit"]
        INC["IncidentService\n(Dedup + Cooldown + State)"]
        HB["HeartbeatMonitorScheduler"]
        REC["ProcessingRecoveryScheduler\n+ StartupRecoveryRunner"]
        OUT["NotificationOutboxService\n+ OutboxScheduler"]
        SSE["RealtimeEventPublisher\n(SSE /api/v1/stream)"]
        UI["Live Operations Dashboard\n(HTML/CSS/JS + localStorage)"]
    end

    EXT["External Notification Service\n(Webhook / PagerDuty / Slack)"]

    D1 -->|HTTP JSON| ING
    ING --> RL --> SVC
    SVC -->|1. Durable write PENDING| DB
    SVC -->|2. Async dispatch| DISP --> WORK
    WORK --> RULE --> INC
    INC -->|same TX| DB
    INC -->|Transactional Outbox| OUT
    OUT -->|Retry w/ backoff| EXT
    HB -->|Poll lastSeenAt| DB
    HB --> INC
    REC -->|Sweep stuck/failed/PENDING| DB
    REC --> DISP
    SVC -->|Live events| SSE --> UI
    INC -->|Live updates| SSE
    UI -->|REST fallback + actions| ING
```

## 2. Event Lifecycle & Data Flow

```mermaid
sequenceDiagram
    participant Dev as Field Device
    participant API as EventController
    participant Ing as IngestionService
    participant DB as Relational DB
    participant Q as Worker Pool
    participant RE as RuleEngineService
    participant Inc as IncidentService
    participant OB as NotificationOutbox
    participant SSE as Dashboard (SSE)

    Dev->>API: POST /api/v1/events (eventId, deviceId, type, timestamp, payload)
    API->>Ing: Validate schema & payload size
    Ing->>Ing: Check token-bucket rate limiter (429 if saturated)
    Ing->>DB: Check UNIQUE(device_id, event_id)
    alt Duplicate event
        Ing-->>Dev: 200 OK { status: "DUPLICATE" }
    else New event
        Ing->>DB: Update device lastSeenAt (max(lastEventAt, occurredAt))
        Ing->>DB: Save DeviceEvent (status=PENDING)
        Ing->>SSE: Push "event" update
        Ing->>Q: Dispatch eventDbId (bounded queue)
        Ing-->>Dev: 202 Accepted { status: "ACCEPTED", outOfOrder, delayed, queued }
    end
    Q->>RE: Evaluate enabled THRESHOLD / EVENT_TYPE rules
    RE->>DB: Insert RuleEvaluation audit row (always)
    alt Rule matched
        RE->>Inc: triggerIncident(ruleId::deviceId)
        Inc->>DB: Open new incident OR dedup into active OPEN/ACK incident
        Inc->>OB: Enqueue notification in SAME transaction
        Inc->>SSE: Push "incident" update
    end
```

## 3. Protocol & Communication Model

| Boundary             | Protocol                                                            | Rationale                                                                                                                                                                                          |
| -------------------- | ------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Device → Platform    | HTTP/JSON (`POST /api/v1/events` & `/events/batch`)                 | Universal across constrained gateways, proxies, and corporate firewalls; trivial retry semantics and clear status codes (`202`, `200`, `400`, `429`).                                              |
| Platform → Dashboard | Server-Sent Events (`GET /api/v1/stream`)                           | One-way real-time server push over plain HTTP with built-in browser `EventSource` reconnection, zero WebSocket handshake complexity, plus periodic keep-alive pings and 15s REST fallback polling. |
| Platform → Notifier  | Pluggable `NotificationClient` (HTTP webhook or simulated provider) | Decoupled behind the Transactional Outbox pattern so downstream outages never block ingestion or lose alerts.                                                                                      |

### Event Schema

```json
{
  "eventId": "dev-blr-01-42-a1b2c3",
  "deviceId": "dev-blr-01",
  "type": "TEMPERATURE_READING",
  "timestamp": "2026-12-19T12:00:00Z",
  "sequenceNumber": 42,
  "payload": {
    "temperature": 86.4,
    "humidity": 52,
    "unit": "C"
  }
}
```

- **Identity & Idempotency Key:** `(deviceId, eventId)` enforced by a database `UNIQUE` constraint (`uk_device_event_id`).
- **Two Timestamps:** `occurredAt` (device event time) vs `receivedAt` (server ingestion time).
- **Ordering Metadata:** Optional monotonic `sequenceNumber` helps detect out-of-order replay even with clock skew.

## 4. How Core Edge Cases Are Handled

### Duplicate Events

1. Fast pre-check via `existsByDeviceIdAndEventId(deviceId, eventId)`.
2. Hard database guard via `UNIQUE(device_id, event_id)` catches concurrent racing duplicates (`DataIntegrityViolationException`).
3. Returns `200 OK` with `status: "DUPLICATE"` idempotently — never creates duplicate rows or duplicate incidents.

### Out-of-Order & Delayed Events

1. Both `occurredAt` and `receivedAt` are stored. Event queries sort by `occurredAt DESC`.
2. `DeviceService` updates `lastEventAt` and `lastSequenceNumber` monotonically (`max` semantics), so late historical events never overwrite newer telemetry or regress sequence state.
3. Events older than `lastEventAt` or with lower `sequenceNumber` are flagged `outOfOrder = true`. Events arriving later than `out-of-order-grace-seconds` are flagged `delayed = true`.
4. Rules still evaluate delayed threshold breaches so historical anomalies are not silently dropped; flags are surfaced in both incident summaries and the dashboard.

### Device Disconnection, Offline Buffering & Reconnection

- Simulated devices persist unsent events to an append-only local JSONL file (`BufferedEventStore`) with ring-buffer eviction to bound disk usage.
- `HeartbeatMonitorScheduler` marks devices `OFFLINE` once `now - lastSeenAt > heartbeatTimeoutSeconds` and evaluates `HEARTBEAT_TIMEOUT` rules.
- Upon reconnection, the device flushes its buffer via `POST /api/v1/events/batch` (deliberately reversed + containing a duplicate in the simulator to prove resilience). The server processes each batch item independently so one malformed entry does not discard valid siblings.

### Incident Deduplication & Flood Protection

- Dedup key: `ruleId::deviceId`.
- If an `OPEN` or `ACKNOWLEDGED` incident already exists for that key, repeated matches increment `occurrenceCount`, advance `lastTriggeredAt`, and attach the event ID (capped at 50 linked events per incident) instead of creating a storm of duplicates.
- After an incident transitions to `RESOLVED`, a configurable `cooldownSeconds` window suppresses immediate re-opening and logs `SKIPPED_COOLDOWN` in `rule_evaluations`.

### Rule Explainability (Why an Incident Was or Was Not Created)

Every evaluation persists a `RuleEvaluation` row recording `outcome` (`CREATED_INCIDENT`, `DEDUPLICATED`, `SKIPPED_COOLDOWN`, `CONDITION_NOT_MET`, `FIELD_MISSING`, `RULE_DISABLED`, `ERROR`) and a human-readable `reason`, queryable at `GET /api/v1/evaluations` and in the dashboard's **Rule Investigation** tab.

## 5. Failure Handling & Guarantees Matrix

| Failure Scenario                   | Chosen Guarantee                                                | Implementation                                                                                                                                                                                                         |
| ---------------------------------- | --------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Same event delivered twice         | **Effectively-once storage & incident evaluation**              | `UNIQUE(device_id, event_id)` + idempotent `200 OK` + incident dedup key.                                                                                                                                              |
| Event accepted, processing fails   | **At-least-once durable processing with bounded retries & DLQ** | Event persisted as `PENDING` _before_ async dispatch; exponential backoff retries (`retry_count`, `next_retry_at`); moves to `DEAD_LETTER` after `maxRetries`.                                                         |
| App or worker restarts mid-flight  | **Crash recovery on restart**                                   | Durable DB state (H2 file / PostgreSQL). `StartupRecoveryRunner` resets interrupted `PROCESSING` rows back to `PENDING` on `ApplicationReadyEvent`. `ProcessingRecoveryScheduler` sweeps stuck rows exceeding timeout. |
| External notification service down | **Zero lost alerts (Transactional Outbox)**                     | `NotificationOutbox` row written in the same DB transaction as the `Incident`. Outbox scheduler retries with exponential backoff; dead-letters after `maxRetries`; supports manual retry endpoint.                     |
| Device offline for minutes         | **No data loss within edge buffer capacity**                    | File-backed ring buffer replays via `/events/batch`; server handles out-of-order & duplicates gracefully.                                                                                                              |
| Burst exceeds processing capacity  | **Graceful backpressure (no OOM)**                              | Ingress token-bucket limiter returns `429 Too Many Requests` + `Retry-After: 2`. Downstream bounded worker queue rejects excess tasks cleanly (`AbortPolicy`) while leaving DB rows `PENDING` for recovery sweeping.   |
| Dashboard loses connection         | **Stale-while-reconnecting UX**                                 | `EventSource` auto-reconnects, offline banner shows last sync time, `localStorage` retains last snapshot, and 15s REST fallback polling updates state if SSE is blocked.                                               |

## 6. Key Trade-Offs & Alternatives Considered

1. **DB-backed async queue vs. Kafka/RabbitMQ**
   - _Choice:_ Persist to relational DB (`PENDING`) + bounded Spring `ThreadPoolTaskExecutor` + recovery sweeper.
   - _Why:_ Zero extra broker infrastructure to run locally, strong transactional consistency for outbox & idempotency, easy to reason about and debug.
   - _Trade-off:_ Higher DB write load at extreme throughput; migration path to Kafka/SQS is documented in `DEPLOYMENT.md`.
2. **HTTP REST vs. MQTT**
   - _Choice:_ HTTP REST (`POST /events` and `/events/batch`).
   - _Why:_ Works cleanly through standard load balancers, simpler local evaluation, explicit per-request error/backpressure feedback.
   - _Trade-off:_ Slightly higher per-message header overhead than MQTT for very tiny telemetry packets (mitigated by batching).
3. **SSE vs. WebSockets**
   - _Choice:_ Server-Sent Events.
   - _Why:_ Dashboard updates are strictly server-to-client; commands use standard REST. SSE auto-reconnects natively and works over HTTP/1.1 & HTTP/2.
4. **No Lombok**
   - _Choice:_ Plain Java 21 `record` DTOs and explicit JPA entity getters/setters.
   - _Why:_ Zero annotation-processor friction across IDEs and JDK builds.

## 7. Known Limitations

- **Single-instance in-memory counters & rate limiter:** Duplicate/invalid counters and the token-bucket limiter are per-JVM; a multi-node deployment should move rate limiting to an API gateway or Redis and counters to Prometheus/Micrometer.
- **No authentication/RBAC yet:** Intentional for prototype simplicity. Production requires device mTLS or signed API keys and operator OAuth2/JWT.
- **Concurrent duplicate race on device `totalEvents`:** Because `recordEventArrival` runs just before `eventRepository.saveAndFlush`, two simultaneous identical events could transiently increment `totalEvents` by 1 before the unique constraint catches the duplicate. Fixable in production by inserting the event row _first_ inside a transaction and updating device telemetry only on insert success.
- **Multi-instance scheduler coordination:** Running multiple `ops-platform` replicas requires distributed locking (e.g., ShedLock or PostgreSQL advisory locks) for the heartbeat monitor, recovery sweeper, and outbox dispatcher.
- **Event retention / archival:** `device_events` and `rule_evaluations` grow continuously; production should partition by time (PostgreSQL native partitioning or TimescaleDB) with automated retention policies.
