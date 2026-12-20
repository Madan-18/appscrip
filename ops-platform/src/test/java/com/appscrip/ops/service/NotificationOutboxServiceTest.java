package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.NotificationOutbox;
import com.appscrip.ops.repository.NotificationOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationOutboxServiceTest {

    @Mock private NotificationOutboxRepository outboxRepository;
    @Mock private NotificationClient notificationClient;
    @Mock private ActivityLogService activityLogService;

    private NotificationOutboxService outboxService;

    @BeforeEach
    void setUp() {
        OpsProperties properties = new OpsProperties();
        properties.getNotifications().setEnabled(true);
        properties.getNotifications().setMaxRetries(2);
        properties.getNotifications().setRetryBaseDelaySeconds(5);
        outboxService = new NotificationOutboxService(
                outboxRepository, notificationClient, activityLogService, properties, new ObjectMapper());
    }

    @Test
    void enqueuesPendingOutboxEntryInTransaction() {
        Incident inc = new Incident();
        inc.setId(12L);
        inc.setDeviceId("dev-1");
        inc.setRuleId(1L);
        inc.setRuleName("High Temp");
        inc.setSeverity(IncidentSeverity.CRITICAL);
        inc.setState(IncidentState.OPEN);
        inc.setTitle("Overheat");
        inc.setSummary("temp=90");
        inc.setOpenedAt(Instant.now());

        when(outboxRepository.save(any(NotificationOutbox.class))).thenAnswer(inv -> inv.getArgument(0));

        NotificationOutbox saved = outboxService.enqueueIncidentNotification(inc, "pagerduty");

        assertNotNull(saved);
        assertEquals(NotificationStatus.PENDING, saved.getStatus());
        assertEquals("pagerduty", saved.getChannel());
        assertEquals(0, saved.getAttemptCount());
    }

    @Test
    void transitionsToRetryingThenDeadLetterWhenExternalServiceIsDown() throws Exception {
        NotificationOutbox item = new NotificationOutbox();
        item.setId(5L);
        item.setIncidentId(12L);
        item.setChannel("ops-oncall");
        item.setPayloadJson("{\"incidentId\":12}");
        item.setStatus(NotificationStatus.PENDING);
        item.setAttemptCount(0);

        when(outboxRepository.findReadyForDispatch(any(), any(), any())).thenReturn(List.of(item));
        doThrow(new IllegalStateException("503 Service Unavailable")).when(notificationClient).send(item);

        assertEquals(0, outboxService.dispatchPendingBatch(10));
        assertEquals(NotificationStatus.RETRYING, item.getStatus());
        assertEquals(1, item.getAttemptCount());
        assertNotNull(item.getNextRetryAt());

        assertEquals(0, outboxService.dispatchPendingBatch(10));
        assertEquals(NotificationStatus.DEAD_LETTER, item.getStatus());
        assertEquals(2, item.getAttemptCount());
        assertNull(item.getNextRetryAt());
        verify(activityLogService).record(eq("NOTIFICATION"), eq("ERROR"), eq(null), eq(12L), contains("DEAD_LETTER"));
    }

    @Test
    void manualRetryResetsDeadLetterItemToPending() {
        NotificationOutbox item = new NotificationOutbox();
        item.setId(7L);
        item.setIncidentId(12L);
        item.setStatus(NotificationStatus.DEAD_LETTER);
        item.setAttemptCount(4);
        item.setLastError("timeout");

        when(outboxRepository.findById(7L)).thenReturn(Optional.of(item));
        when(outboxRepository.save(any(NotificationOutbox.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = outboxService.retryNow(7L);

        assertEquals(NotificationStatus.PENDING, response.status());
        assertEquals(0, response.attemptCount());
        assertNull(response.lastError());
    }
}
