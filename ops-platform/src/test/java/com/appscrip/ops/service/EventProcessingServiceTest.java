package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.repository.DeviceEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventProcessingServiceTest {

    @Mock
    private DeviceEventRepository eventRepository;
    @Mock
    private RuleEngineService ruleEngineService;
    @Mock
    private ActivityLogService activityLogService;

    private EventProcessingService processingService;
    private OpsProperties properties;

    @BeforeEach
    void setUp() {
        properties = new OpsProperties();
        properties.getProcessing().setMaxRetries(2);
        properties.getProcessing().setRetryBaseDelaySeconds(5);
        properties.getProcessing().setStuckProcessingTimeoutSeconds(30);
        processingService = new EventProcessingService(
                eventRepository, ruleEngineService, activityLogService, properties);
    }

    private DeviceEvent pendingEvent(int retryCount) {
        DeviceEvent e = new DeviceEvent();
        e.setId(1L);
        e.setEventId("evt-1");
        e.setDeviceId("dev-1");
        e.setEventType("TEMPERATURE_READING");
        e.setProcessingStatus(EventProcessingStatus.PENDING);
        e.setRetryCount(retryCount);
        e.setOccurredAt(Instant.now());
        e.setReceivedAt(Instant.now());
        e.setPayloadJson("{\"temperature\":85}");
        return e;
    }

    @Test
    void marksEventProcessedOnSuccess() {
        DeviceEvent event = pendingEvent(0);
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));

        boolean ok = processingService.processEventById(1L);

        assertTrue(ok);
        assertEquals(EventProcessingStatus.PROCESSED, event.getProcessingStatus());
        assertNotNull(event.getProcessedAt());
        assertNull(event.getLastError());
    }

    @Test
    void schedulesRetryWithBackoffOnFirstFailure() throws Exception {
        DeviceEvent event = pendingEvent(0);
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        doThrow(new RuntimeException("transient DB hiccup")).when(ruleEngineService).evaluateEvent(event);

        boolean ok = processingService.processEventById(1L);

        assertFalse(ok);
        assertEquals(EventProcessingStatus.FAILED, event.getProcessingStatus());
        assertEquals(1, event.getRetryCount());
        assertNotNull(event.getNextRetryAt());
        assertEquals("transient DB hiccup", event.getLastError());
    }

    @Test
    void movesEventToDeadLetterAfterMaxRetries() throws Exception {
        DeviceEvent event = pendingEvent(1);
        when(eventRepository.findById(1L)).thenReturn(Optional.of(event));
        doThrow(new RuntimeException("poison payload")).when(ruleEngineService).evaluateEvent(event);

        boolean ok = processingService.processEventById(1L);

        assertFalse(ok);
        assertEquals(EventProcessingStatus.DEAD_LETTER, event.getProcessingStatus());
        assertEquals(2, event.getRetryCount());
        assertNull(event.getNextRetryAt());
        verify(activityLogService).record(eq("PIPELINE"), eq("ERROR"), eq("dev-1"), eq(null), contains("DEAD_LETTER"));
    }

    @Test
    void recoversStuckProcessingEventsBackToPending() {
        DeviceEvent stuck = pendingEvent(0);
        stuck.setProcessingStatus(EventProcessingStatus.PROCESSING);
        stuck.setProcessingStartedAt(Instant.now().minusSeconds(120));

        when(eventRepository.findStuckInProcessing(eq(EventProcessingStatus.PROCESSING), any(), any()))
                .thenReturn(List.of(stuck));

        int recovered = processingService.recoverStuckEvents();

        assertEquals(1, recovered);
        assertEquals(EventProcessingStatus.PENDING, stuck.getProcessingStatus());
        assertNull(stuck.getProcessingStartedAt());
    }
}

