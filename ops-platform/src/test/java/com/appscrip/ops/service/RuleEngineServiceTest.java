package com.appscrip.ops.service;

import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.EvaluationOutcome;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.domain.model.RuleEvaluation;
import com.appscrip.ops.repository.RuleEvaluationRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuleEngineServiceTest {

    @Mock
    private RuleRepository ruleRepository;
    @Mock
    private RuleEvaluationRepository evaluationRepository;
    @Mock
    private IncidentService incidentService;

    private RuleEngineService ruleEngineService;

    @BeforeEach
    void setUp() {
        ruleEngineService = new RuleEngineService(
                ruleRepository, evaluationRepository, incidentService, new ObjectMapper());
    }

    private Rule thresholdRule() {
        Rule r = new Rule();
        r.setId(1L);
        r.setName("High Temperature");
        r.setRuleType(RuleType.THRESHOLD);
        r.setSeverity(IncidentSeverity.CRITICAL);
        r.setEventType("TEMPERATURE_READING");
        r.setPayloadField("temperature");
        r.setOperator(ComparisonOperator.GT);
        r.setThresholdValue(80.0);
        r.setEnabled(true);
        return r;
    }

    private DeviceEvent event(String type, String payloadJson) {
        DeviceEvent e = new DeviceEvent();
        e.setEventId("evt-100");
        e.setDeviceId("dev-blr-01");
        e.setEventType(type);
        e.setOccurredAt(Instant.now());
        e.setReceivedAt(Instant.now());
        e.setPayloadJson(payloadJson);
        return e;
    }

    @Test
    void triggersIncidentWhenThresholdExceeded() throws Exception {
        Rule rule = thresholdRule();
        Incident inc = new Incident();
        inc.setId(42L);
        when(ruleRepository.findByEnabledTrue()).thenReturn(List.of(rule));
        when(incidentService.triggerIncident(eq(rule), eq("dev-blr-01"), eq("evt-100"), any(), any(), any()))
                .thenReturn(new IncidentService.IncidentTriggerResult(
                        EvaluationOutcome.CREATED_INCIDENT, inc, "Created new CRITICAL incident #42"));

        ruleEngineService.evaluateEvent(event("TEMPERATURE_READING", "{\"temperature\":87.5}"));

        ArgumentCaptor<RuleEvaluation> captor = ArgumentCaptor.forClass(RuleEvaluation.class);
        verify(evaluationRepository).save(captor.capture());
        assertEquals(EvaluationOutcome.CREATED_INCIDENT, captor.getValue().getOutcome());
        assertEquals(42L, captor.getValue().getIncidentId());
    }

    @Test
    void recordsConditionNotMetAuditWhenBelowThreshold() throws Exception {
        when(ruleRepository.findByEnabledTrue()).thenReturn(List.of(thresholdRule()));

        ruleEngineService.evaluateEvent(event("TEMPERATURE_READING", "{\"temperature\":24.0}"));

        verify(incidentService, never()).triggerIncident(any(), any(), any(), any(), any(), any());
        ArgumentCaptor<RuleEvaluation> captor = ArgumentCaptor.forClass(RuleEvaluation.class);
        verify(evaluationRepository).save(captor.capture());
        assertEquals(EvaluationOutcome.CONDITION_NOT_MET, captor.getValue().getOutcome());
        assertTrue(captor.getValue().getReason().contains("did not satisfy"));
    }

    @Test
    void recordsFieldMissingAuditWhenPayloadFieldAbsent() throws Exception {
        when(ruleRepository.findByEnabledTrue()).thenReturn(List.of(thresholdRule()));

        ruleEngineService.evaluateEvent(event("TEMPERATURE_READING", "{\"humidity\":50}"));

        verify(incidentService, never()).triggerIncident(any(), any(), any(), any(), any(), any());
        ArgumentCaptor<RuleEvaluation> captor = ArgumentCaptor.forClass(RuleEvaluation.class);
        verify(evaluationRepository).save(captor.capture());
        assertEquals(EvaluationOutcome.FIELD_MISSING, captor.getValue().getOutcome());
    }

    @Test
    void throwsOnSimulatedProcessingFailureFlag() {
        when(ruleRepository.findByEnabledTrue()).thenReturn(List.of(thresholdRule()));

        assertThrows(IllegalStateException.class, () ->
                ruleEngineService.evaluateEvent(event("TEMPERATURE_READING", "{\"_simulateFailure\":true}")));
    }
}

