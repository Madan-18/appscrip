package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.dto.request.BatchEventIngestRequest;
import com.appscrip.ops.dto.request.EventIngestRequest;
import com.appscrip.ops.dto.response.BatchEventIngestResponse;
import com.appscrip.ops.dto.response.EventIngestResponse;
import com.appscrip.ops.exception.RateLimitExceededException;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.resilience.EventProcessingDispatcher;
import com.appscrip.ops.resilience.IngestionRateLimiter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IngestionServiceTest {

    @Mock
    private DeviceEventRepository eventRepository;
    @Mock
    private DeviceService deviceService;
    @Mock
    private EventProcessingDispatcher dispatcher;
    @Mock
    private RealtimeEventPublisher eventPublisher;

    private IngestionRateLimiter rateLimiter;
    private IngestionService ingestionService;

    @BeforeEach
    void setUp() {
        OpsProperties properties = new OpsProperties();
        properties.getIngestion().setOutOfOrderGraceSeconds(10);
        properties.getIngestion().setMaxBatchSize(100);
        rateLimiter = new IngestionRateLimiter(100, 100);
        ingestionService = new IngestionService(
                eventRepository, deviceService, dispatcher, rateLimiter,
                eventPublisher, properties, new ObjectMapper());
    }

    @Test
    void acceptsValidEventAndFlagsDelayedOutOfOrder() {
        Instant oldTs = Instant.now().minusSeconds(120);
        EventIngestRequest req = new EventIngestRequest(
                "evt-1", "dev-1", "TEMPERATURE_READING", oldTs, 2L, Map.of("temperature", 82.0));

        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "evt-1")).thenReturn(false);
        when(deviceService.recordEventArrival(any(), any(), any(), any(), any())).thenReturn(true);
        when(eventRepository.saveAndFlush(any(DeviceEvent.class))).thenAnswer(inv -> {
            DeviceEvent e = inv.getArgument(0);
            e.setId(10L);
            return e;
        });
        when(dispatcher.dispatch(10L)).thenReturn(true);

        EventIngestResponse resp = ingestionService.ingestSingle(req);

        assertEquals("ACCEPTED", resp.status());
        assertFalse(resp.duplicate());
        assertTrue(resp.outOfOrder());
        assertTrue(resp.delayed());
        assertTrue(resp.queued());
    }

    @Test
    void ignoresDuplicateEventIdempotently() {
        EventIngestRequest req = new EventIngestRequest(
                "evt-dup", "dev-1", "HEARTBEAT", Instant.now(), 1L, Map.of("ok", true));
        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "evt-dup")).thenReturn(true);

        EventIngestResponse resp = ingestionService.ingestSingle(req);

        assertEquals("DUPLICATE", resp.status());
        assertTrue(resp.duplicate());
        assertEquals(1L, ingestionService.getDuplicateRejectedCount());
        verify(eventRepository, never()).saveAndFlush(any());
        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void handlesConcurrentDuplicateCaughtByDatabaseUniqueConstraint() {
        EventIngestRequest req = new EventIngestRequest(
                "evt-race", "dev-1", "HEARTBEAT", Instant.now(), 1L, Map.of("ok", true));
        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "evt-race")).thenReturn(false);
        when(eventRepository.saveAndFlush(any(DeviceEvent.class)))
                .thenThrow(new DataIntegrityViolationException("uk_device_event_id violation"));

        EventIngestResponse resp = ingestionService.ingestSingle(req);

        assertEquals("DUPLICATE", resp.status());
        assertTrue(resp.duplicate());
        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void batchRejectsMalformedItemWithoutDroppingValidOrDuplicateSiblings() {
        Map<String, Object> validItem = Map.of(
                "eventId", "b-1",
                "deviceId", "dev-1",
                "type", "TEMPERATURE_READING",
                "timestamp", Instant.now().toString(),
                "payload", Map.of("temperature", 25.0));
        Map<String, Object> dupItem = Map.of(
                "eventId", "b-dup",
                "deviceId", "dev-1",
                "type", "HEARTBEAT",
                "timestamp", Instant.now().toString(),
                "payload", Map.of("ok", true));
        Map<String, Object> badItem = Map.of(
                "eventId", "b-bad",
                "deviceId", "dev-1",
                "type", "TEMPERATURE_READING",
                "timestamp", "NOT_A_TIMESTAMP",
                "payload", Map.of("temperature", 30.0));

        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "b-1")).thenReturn(false);
        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "b-dup")).thenReturn(true);
        when(eventRepository.saveAndFlush(any(DeviceEvent.class))).thenAnswer(inv -> {
            DeviceEvent e = inv.getArgument(0);
            e.setId(22L);
            return e;
        });
        when(dispatcher.dispatch(22L)).thenReturn(true);

        BatchEventIngestResponse resp = ingestionService.ingestBatch(
                new BatchEventIngestRequest(List.of(validItem, dupItem, badItem)));

        assertEquals(3, resp.totalReceived());
        assertEquals(1, resp.acceptedCount());
        assertEquals(1, resp.duplicateCount());
        assertEquals(1, resp.rejectedCount());
    }

    @Test
    void throwsRateLimitExceededWhenBurstExhausted() {
        OpsProperties props = new OpsProperties();
        IngestionRateLimiter tightLimiter = new IngestionRateLimiter(1, 1);
        IngestionService tightService = new IngestionService(
                eventRepository, deviceService, dispatcher, tightLimiter,
                eventPublisher, props, new ObjectMapper());

        EventIngestRequest req1 = new EventIngestRequest(
                "r-1", "dev-1", "HEARTBEAT", Instant.now(), 1L, Map.of());
        EventIngestRequest req2 = new EventIngestRequest(
                "r-2", "dev-1", "HEARTBEAT", Instant.now(), 2L, Map.of());

        when(eventRepository.existsByDeviceIdAndEventId("dev-1", "r-1")).thenReturn(false);
        when(eventRepository.saveAndFlush(any(DeviceEvent.class))).thenAnswer(inv -> {
            DeviceEvent e = inv.getArgument(0);
            e.setId(1L);
            return e;
        });

        tightService.ingestSingle(req1);
        assertThrows(RateLimitExceededException.class, () -> tightService.ingestSingle(req2));
    }
}

