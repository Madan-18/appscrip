# Deployment, Monitoring & Scaling Notes

## 1. Reference Production Topology

```mermaid
flowchart TB
    DEV["Field Devices (mTLS / Device Tokens)"] --> APIGW["API Gateway / WAF\n(TLS, Per-Device Rate Limit)"]
    APIGW --> ING["Ingestion Service Pods\n(Stateless, HPA autoscaled)"]
    ING --> KAFKA["Message Broker (Kafka / SQS)\nPartitioned by deviceId"]
    KAFKA --> WORK["Event Processor Workers\n(Horizontally Scaled Consumers)"]
    WORK --> PG[("PostgreSQL / TimescaleDB\nPrimary + Read Replica\nTime-Partitioned Tables")]
    WORK --> OB["Outbox Relay (Debezium / Worker)"]
    OB --> NOTIFY["Slack / PagerDuty / Email"]
    OPS["Operators (SSO / OIDC)"] --> CDN["Frontend + API\n(SSE via Redis Pub/Sub Fanout)"]
    CDN --> PG
```

## 2. Containerized Local / Staging Deployment

The repository includes a multi-stage [`Dockerfile`](../Dockerfile) and [`docker-compose.yml`](../docker-compose.yml) running:

- `postgres:16-alpine` with healthchecks and persistent volume `pgdata`
- `ops-platform` with `SPRING_PROFILES_ACTIVE=postgres`, graceful shutdown, and Actuator healthcheck
- Optional `device-simulator` under the `simulator` profile

```bash
# Start platform + PostgreSQL
docker compose up --build -d

# Start platform + PostgreSQL + simulated fleet
docker compose --profile simulator up --build -d
```

### Production Configuration Overrides

Set via environment variables or Kubernetes Secrets/ConfigMaps:

- `SPRING_PROFILES_ACTIVE=postgres`
- `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
- `OPS_INGESTION_RATE_LIMIT_PER_SECOND`, `OPS_INGESTION_MAX_BURST`
- `OPS_PROCESSING_CORE_WORKERS`, `OPS_PROCESSING_MAX_WORKERS`, `OPS_PROCESSING_QUEUE_CAPACITY`
- `OPS_NOTIFICATIONS_WEBHOOK_URL` (PagerDuty / Slack / OpsGenie webhook)
- Disable H2 console in all non-local profiles (already disabled in `application-postgres.yml`).

## 3. Observability & Monitoring

### Health Checks

- **Liveness:** `GET /actuator/health/liveness`
- **Readiness / Custom Ops Health:** `GET /actuator/health` and `GET /api/v1/health`
  - Reports `UP` normally, `DEGRADED` when `deadLetterEvents > 0`, `deadLetterNotifications > 0`, or simulated outage is active.
  - Exposes `queueDepth`, `activeWorkers`, `deferredBackpressureCount`, `pendingEvents`, `deadLetterEvents`, `deadLetterNotifications`.

### Logging

- Structured pattern configured in `logback-spring.xml` including MDC correlation fields:
  `corr=<correlationId> device=<deviceId> event=<eventId>`
- In production, ship JSON logs (e.g., `logstash-logback-encoder`) to Loki / ELK / CloudWatch for end-to-end event tracing across ingestion, rule evaluation, and notification dispatch.

### Recommended Metrics & Alerts (Prometheus + Grafana)

Add `micrometer-registry-prometheus` in production and alert on:

- **Ingestion:** `http_server_requests` p95 latency > 250ms, 429 rate spike, 400 malformed payload spike per device
- **Pipeline Health:** `pendingEvents` age > 60s, `queueDepth > 80%` capacity, `deadLetterEvents > 0`
- **Notifications:** `retryingNotifications` growing continuously, `deadLetterNotifications > 0`
- **Fleet:** sudden drop in `onlineDevices` (>10% offline within 2 minutes indicates network/gateway issue rather than isolated device fault)

## 4. Scaling Strategy

| Stage               | Fleet Size             | Recommended Changes                                                                                                                                                                                                                                            |
| ------------------- | ---------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Prototype (current) | 1–100 devices          | Single `ops-platform` instance + PostgreSQL; DB-backed durable queue.                                                                                                                                                                                          |
| Growth              | 100–5,000 devices      | Multiple stateless `ops-platform` pods behind LB; add ShedLock/advisory locks for schedulers; Redis Pub/Sub for cross-pod SSE broadcast; Redis token-bucket rate limiter.                                                                                      |
| Enterprise          | 5,000–100,000+ devices | Split Ingestion API from Rule/Incident Workers via **Kafka/SQS partitioned by `deviceId`** (preserves per-device ordering & absorbs massive reconnect bursts); migrate `device_events` to **TimescaleDB** or ClickHouse with retention & compression policies. |

## 5. Security, Backup & Disaster Recovery

- **Device Authentication:** mTLS client certificates or per-device rotated API keys scoped to `deviceId` (prevents spoofing).
- **Operator Auth:** OAuth2/OIDC SSO with role-based access (`VIEWER`, `OPERATOR`, `ADMIN` for rule mutations and DLQ replay).
- **Backups:** Automated daily PostgreSQL snapshots + WAL archiving (Point-in-Time Recovery, RPO ≤ 5 min, RTO ≤ 30 min).
- **Schema Migrations:** Introduce **Flyway** or **Liquibase** (replace `hibernate.ddl-auto: update` before first production release).
- **Graceful Shutdown:** Already enabled (`server.shutdown: graceful`, `timeout-per-shutdown-phase: 15s`, executor waits for in-flight workers).
