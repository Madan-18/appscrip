package com.appscrip.ops.service;

import com.appscrip.ops.domain.enums.EvaluationOutcome;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.dto.request.IncidentActionRequest;
import com.appscrip.ops.dto.response.IncidentResponse;
import com.appscrip.ops.exception.InvalidStateTransitionException;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.repository.IncidentRepository;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    @Mock
    private IncidentRepository incidentRepository;
    @Mock
    private DeviceEventRepository eventRepository;
    @Mock
    private NotificationOutboxService notificationOutboxService;
    @Mock
    private ActivityLogService activityLogService;
    @Mock
    private RealtimeEventPublisher eventPublisher;

    private IncidentService incidentService;

    @BeforeEach
    void setUp() {
        incidentService = new IncidentService(
                incidentRepository, eventRepository, notificationOutboxService,
                activityLogService, eventPublisher, new ObjectMapper());
    }

    private Rule sampleRule(int cooldownSeconds) {
        Rule rule = new Rule();
        rule.setId(10L);
        rule.setName("High Temp");
        rule.setRuleType(RuleType.THRESHOLD);
        rule.setSeverity(IncidentSeverity.CRITICAL);
        rule.setCooldownSeconds(cooldownSeconds);
        rule.setNotifyChannel("ops-oncall");
        return rule;
    }

    @Test
    void createsIncidentAndEnqueuesOutboxNotificationWhenNoActiveIncidentExists() {
        Rule rule = sampleRule(60);
        when(incidentRepository.findFirstByDedupKeyAndStateInOrderByOpenedAtDesc(
                eq("10::dev-1"), any())).thenReturn(Optional.empty());
        when(incidentRepository.findFirstByDedupKeyAndStateOrderByResolvedAtDesc(
                eq("10::dev-1"), eq(IncidentState.RESOLVED))).thenReturn(Optional.empty());
        when(incidentRepository.save(any(Incident.class))).thenAnswer(inv -> {
            Incident i = inv.getArgument(0);
            i.setId(99L);
            return i;
        });

        IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                rule, "dev-1", "evt-1", "Overheat", "Temp > 80", Instant.now());

        assertEquals(EvaluationOutcome.CREATED_INCIDENT, result.outcome());
        assertEquals(99L, result.incident().getId());
        assertEquals(IncidentState.OPEN, result.incident().getState());
        verify(notificationOutboxService).enqueueIncidentNotification(result.incident(), "ops-oncall");
    }

    @Test
    void deduplicatesRepeatedMatchingEventsIntoActiveIncident() {
        Rule rule = sampleRule(60);
        Incident active = new Incident();
        active.setId(55L);
        active.setRuleId(10L);
        active.setDeviceId("dev-1");
        active.setState(IncidentState.OPEN);
        active.setSeverity(IncidentSeverity.CRITICAL);
        active.setOccurrenceCount(2L);
        active.setOpenedAt(Instant.now().minusSeconds(30));
        active.setLastTriggeredAt(Instant.now().minusSeconds(10));
        active.getAssociatedEventIds().add("evt-1");

        when(incidentRepository.findFirstByDedupKeyAndStateInOrderByOpenedAtDesc(
                eq("10::dev-1"), any())).thenReturn(Optional.of(active));
        when(incidentRepository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                rule, "dev-1", "evt-2", "Overheat", "Temp > 80", Instant.now());

        assertEquals(EvaluationOutcome.DEDUPLICATED, result.outcome());
        assertEquals(3L, result.incident().getOccurrenceCount());
        assertEquals(List.of("evt-1", "evt-2"), result.incident().getAssociatedEventIds());
        verify(notificationOutboxService, never()).enqueueIncidentNotification(any(), any());
    }

    @Test
    void suppressesNewIncidentDuringCooldownWindowAfterResolution() {
        Rule rule = sampleRule(120);
        Incident resolved = new Incident();
        resolved.setId(77L);
        resolved.setState(IncidentState.RESOLVED);
        resolved.setResolvedAt(Instant.now().minusSeconds(20));

        when(incidentRepository.findFirstByDedupKeyAndStateInOrderByOpenedAtDesc(
                eq("10::dev-1"), any())).thenReturn(Optional.empty());
        when(incidentRepository.findFirstByDedupKeyAndStateOrderByResolvedAtDesc(
                eq("10::dev-1"), eq(IncidentState.RESOLVED))).thenReturn(Optional.of(resolved));

        IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                rule, "dev-1", "evt-3", "Overheat", "Temp > 80", Instant.now());

        assertEquals(EvaluationOutcome.SKIPPED_COOLDOWN, result.outcome());
        verify(incidentRepository, never()).save(any());
        verify(notificationOutboxService, never()).enqueueIncidentNotification(any(), any());
    }

    @Test
    void transitionsOpenToAcknowledgedToResolvedAndRejectsAckAfterResolve() {
        Incident inc = new Incident();
        inc.setId(1L);
        inc.setRuleId(10L);
        inc.setRuleName("High Temp");
        inc.setDeviceId("dev-1");
        inc.setTitle("Overheat");
        inc.setSeverity(IncidentSeverity.CRITICAL);
        inc.setState(IncidentState.OPEN);
        inc.setOpenedAt(Instant.now());
        inc.setLastTriggeredAt(Instant.now());

        when(incidentRepository.findById(1L)).thenReturn(Optional.of(inc));
        when(incidentRepository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        IncidentResponse acked = incidentService.acknowledge(1L, new IncidentActionRequest("alice", null));
        assertEquals(IncidentState.ACKNOWLEDGED, acked.state());
        assertEquals("alice", acked.acknowledgedBy());
        assertNotNull(acked.acknowledgedAt());

        IncidentResponse resolved = incidentService.resolve(1L, new IncidentActionRequest("bob", "Fan restarted"));
        assertEquals(IncidentState.RESOLVED, resolved.state());
        assertEquals("bob", resolved.resolvedBy());
        assertEquals("Fan restarted", resolved.resolutionNote());

        assertThrows(InvalidStateTransitionException.class,
                () -> incidentService.acknowledge(1L, new IncidentActionRequest("alice", null)));
    }
}

