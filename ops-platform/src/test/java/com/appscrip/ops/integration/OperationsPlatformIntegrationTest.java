package com.appscrip.ops.integration;

import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.domain.model.NotificationOutbox;
import com.appscrip.ops.dto.request.BatchEventIngestRequest;
import com.appscrip.ops.dto.request.EventIngestRequest;
import com.appscrip.ops.dto.request.IncidentActionRequest;
import com.appscrip.ops.dto.request.RuleCreateRequest;
import com.appscrip.ops.dto.response.BatchEventIngestResponse;
import com.appscrip.ops.dto.response.IncidentResponse;
import com.appscrip.ops.repository.ActivityLogRepository;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.repository.DeviceRepository;
import com.appscrip.ops.repository.IncidentRepository;
import com.appscrip.ops.repository.NotificationOutboxRepository;
import com.appscrip.ops.repository.RuleEvaluationRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.appscrip.ops.service.EventProcessingService;
import com.appscrip.ops.service.IncidentService;
import com.appscrip.ops.service.IngestionService;
import com.appscrip.ops.service.NotificationClient;
import com.appscrip.ops.service.NotificationOutboxService;
import com.appscrip.ops.service.RuleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class OperationsPlatformIntegrationTest {

    @Autowired private IngestionService ingestionService;
    @Autowired private EventProcessingService processingService;
    @Autowired private RuleService ruleService;
    @Autowired private IncidentService incidentService;
    @Autowired private NotificationOutboxService outboxService;
    @Autowired private NotificationClient notificationClient;

    @Autowired private DeviceEventRepository eventRepository;
    @Autowired private IncidentRepository incidentRepository;
    @Autowired private RuleRepository ruleRepository;
    @Autowired private RuleEvaluationRepository evaluationRepository;
    @Autowired private NotificationOutboxRepository outboxRepository;
    @Autowired private DeviceRepository deviceRepository;
    @Autowired private ActivityLogRepository activityLogRepository;

    @BeforeEach
    void cleanDatabase() {
        notificationClient.setOutageSimulated(false);
        outboxRepository.deleteAll();
        evaluationRepository.deleteAll();
        incidentRepository.deleteAll();
        eventRepository.deleteAll();
        ruleRepository.deleteAll();
        activityLogRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    void endToEndThresholdEventCreatesSingleDeduplicatedIncidentAndSupportsAckResolve() throws InterruptedException {
        ruleService.create(new RuleCreateRequest(
                "High Temp E2E", "temp > 80", RuleType.THRESHOLD, IncidentSeverity.CRITICAL,
                "TEMPERATURE_READING", null, "temperature", ComparisonOperator.GT, 80.0,
                null, 60, "ops-oncall", true));

        Instant now = Instant.now();
        // First breach -> opens incident #1
        var r1 = ingestionService.ingestSingle(new EventIngestRequest(
                "e2e-1", "dev-e2e", "TEMPERATURE_READING", now, 1L, Map.of("temperature", 86.0)));
        // Exact duplicate -> ignored
        var dup = ingestionService.ingestSingle(new EventIngestRequest(
                "e2e-1", "dev-e2e", "TEMPERATURE_READING", now, 1L, Map.of("temperature", 86.0)));
        // Second distinct breach -> deduplicated into same incident (occurrenceCount = 2)
        var r2 = ingestionService.ingestSingle(new EventIngestRequest(
                "e2e-2", "dev-e2e", "TEMPERATURE_READING", now.plusSeconds(2), 2L, Map.of("temperature", 91.5)));

        assertEquals("ACCEPTED", r1.status());
        assertEquals("DUPLICATE", dup.status());
        assertEquals("ACCEPTED", r2.status());

        // Wait briefly for async executor workers to finish rule evaluation.
        awaitAllProcessed(2);

        List<IncidentResponse> incidents = incidentService.list(null, "dev-e2e", 10);
        assertEquals(1, incidents.size(), "Repeated matching events must not create duplicate incidents");
        IncidentResponse inc = incidents.get(0);
        assertEquals(IncidentState.OPEN, inc.state());
        assertEquals(2L, inc.occurrenceCount());

        IncidentResponse acked = incidentService.acknowledge(inc.id(), new IncidentActionRequest("oncall-1", null));
        assertEquals(IncidentState.ACKNOWLEDGED, acked.state());

        IncidentResponse resolved = incidentService.resolve(inc.id(), new IncidentActionRequest("oncall-1", "Cooled down"));
        assertEquals(IncidentState.RESOLVED, resolved.state());

        // Ensure outbox notification can be dispatched.
        int sent = outboxService.dispatchPendingBatch(10);
        assertTrue(sent >= 1);
    }

    @Test
    void notificationOutageRetainsAlertInOutboxUntilProviderRecovers() throws InterruptedException {
        ruleService.create(new RuleCreateRequest(
                "Critical Error E2E", "event type match", RuleType.EVENT_TYPE, IncidentSeverity.CRITICAL,
                "CRITICAL_ERROR", null, null, null, null, null, 30, "pagerduty", true));

        notificationClient.setOutageSimulated(true);
        ingestionService.ingestSingle(new EventIngestRequest(
                "err-1", "dev-outage", "CRITICAL_ERROR", Instant.now(), 1L, Map.of("code", "E500")));

        awaitAllProcessed(1);

        List<NotificationOutbox> outboxItems = outboxRepository.findAll();
        assertEquals(1, outboxItems.size());

        // Dispatch fails while outage simulated -> RETRYING (alert NOT lost!)
        assertEquals(0, outboxService.dispatchPendingBatch(10));
        NotificationOutbox afterFail = outboxRepository.findById(outboxItems.get(0).getId()).orElseThrow();
        assertEquals(NotificationStatus.RETRYING, afterFail.getStatus());

        // Provider recovers -> manual retry / next scheduled sweep delivers alert!
        notificationClient.setOutageSimulated(false);
        outboxService.retryNow(afterFail.getId());
        assertEquals(1, outboxService.dispatchPendingBatch(10));
        NotificationOutbox afterRecover = outboxRepository.findById(afterFail.getId()).orElseThrow();
        assertEquals(NotificationStatus.SENT, afterRecover.getStatus());
    }

    @Test
    void batchReplayHandlesOutOfOrderDuplicateAndMalformedItemsSafely() {
        Instant tNew = Instant.now();
        Instant tOld = tNew.minusSeconds(120);

        BatchEventIngestResponse resp = ingestionService.ingestBatch(new BatchEventIngestRequest(List.of(
                Map.of("eventId", "rep-2", "deviceId", "dev-rep", "type", "TEMPERATURE_READING",
                        "timestamp", tNew.toString(), "sequenceNumber", 2, "payload", Map.of("temperature", 25.0)),
                Map.of("eventId", "rep-1", "deviceId", "dev-rep", "type", "TEMPERATURE_READING",
                        "timestamp", tOld.toString(), "sequenceNumber", 1, "payload", Map.of("temperature", 24.0)),
                Map.of("eventId", "rep-1", "deviceId", "dev-rep", "type", "TEMPERATURE_READING",
                        "timestamp", tOld.toString(), "sequenceNumber", 1, "payload", Map.of("temperature", 24.0)),
                Map.of("eventId", "rep-bad", "deviceId", "dev-rep", "type", "TEMPERATURE_READING",
                        "timestamp", "bad-date", "payload", Map.of("temperature", 24.0))
        )));

        assertEquals(4, resp.totalReceived());
        assertEquals(2, resp.acceptedCount());
        assertEquals(1, resp.duplicateCount());
        assertEquals(1, resp.rejectedCount());

        DeviceEvent older = eventRepository.findByDeviceIdAndEventId("dev-rep", "rep-1").orElseThrow();
        assertTrue(older.isOutOfOrder());
        assertTrue(older.isDelayed());
    }

    @Test
    void startupRecoveryResetsInterruptedProcessingEvents() {
        DeviceEvent evt = new DeviceEvent();
        evt.setEventId("stuck-1");
        evt.setDeviceId("dev-crash");
        evt.setEventType("HEARTBEAT");
        evt.setOccurredAt(Instant.now());
        evt.setReceivedAt(Instant.now());
        evt.setPayloadJson("{}");
        evt.setProcessingStatus(EventProcessingStatus.PROCESSING);
        evt.setProcessingStartedAt(Instant.now().minusSeconds(10));
        eventRepository.save(evt);

        int reset = processingService.resetAllInFlightOnStartup();
        assertEquals(1, reset);

        DeviceEvent reloaded = eventRepository.findByDeviceIdAndEventId("dev-crash", "stuck-1").orElseThrow();
        assertEquals(EventProcessingStatus.PENDING, reloaded.getProcessingStatus());
    }

    private void awaitAllProcessed(int expectedCount) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            long processed = eventRepository.countByProcessingStatus(EventProcessingStatus.PROCESSED);
            if (processed >= expectedCount) {
                return;
            }
            Thread.sleep(50);
        }
    }
}

