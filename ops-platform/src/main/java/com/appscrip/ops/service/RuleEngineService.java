package com.appscrip.ops.service;

import com.appscrip.ops.domain.enums.EvaluationOutcome;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.domain.model.RuleEvaluation;
import com.appscrip.ops.dto.response.RuleEvaluationResponse;
import com.appscrip.ops.repository.RuleEvaluationRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class RuleEngineService {

    private final RuleRepository ruleRepository;
    private final RuleEvaluationRepository evaluationRepository;
    private final IncidentService incidentService;
    private final ObjectMapper objectMapper;

    public RuleEngineService(RuleRepository ruleRepository,
                             RuleEvaluationRepository evaluationRepository,
                             IncidentService incidentService,
                             ObjectMapper objectMapper) {
        this.ruleRepository = ruleRepository;
        this.evaluationRepository = evaluationRepository;
        this.incidentService = incidentService;
        this.objectMapper = objectMapper;
    }

    /**
     * Evaluates all enabled event-based rules against a persisted DeviceEvent.
     * Writes a RuleEvaluation audit record so operators can always explain why an incident was or was not created.
     */
    @Transactional
    public void evaluateEvent(DeviceEvent event) throws Exception {
        List<Rule> enabledRules = ruleRepository.findByEnabledTrue();
        if (enabledRules.isEmpty()) {
            return;
        }

        Map<String, Object> payload = objectMapper.readValue(
                event.getPayloadJson(), new TypeReference<Map<String, Object>>() {});

        // Test/failure hook: allows demonstrating accepted-event processing failure & DLQ recovery safely.
        if (Boolean.TRUE.equals(payload.get("_simulateFailure"))) {
            throw new IllegalStateException("Simulated downstream processing failure for event " + event.getEventId());
        }

        for (Rule rule : enabledRules) {
            if (rule.getRuleType() == RuleType.HEARTBEAT_TIMEOUT) {
                continue;
            }
            if (!matchesScope(rule, event)) {
                continue;
            }
            evaluateSingleRule(rule, event, payload);
        }
    }

    @Transactional
    public void recordEvaluation(Rule rule, String deviceId, String eventId,
                                 Long incidentId, EvaluationOutcome outcome, String reason) {
        evaluationRepository.save(new RuleEvaluation(
                rule.getId(), rule.getName(), deviceId, eventId, incidentId, outcome, reason));
    }

    @Transactional(readOnly = true)
    public List<RuleEvaluationResponse> listRecent(String deviceId, String eventId, Long ruleId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        PageRequest page = PageRequest.of(0, safeLimit);
        List<RuleEvaluation> rows;
        if (eventId != null && !eventId.isBlank()) {
            rows = evaluationRepository.findByEventIdOrderByEvaluatedAtDesc(eventId.trim(), page);
        } else if (deviceId != null && !deviceId.isBlank()) {
            rows = evaluationRepository.findByDeviceIdOrderByEvaluatedAtDesc(deviceId.trim(), page);
        } else if (ruleId != null) {
            rows = evaluationRepository.findByRuleIdOrderByEvaluatedAtDesc(ruleId, page);
        } else {
            rows = evaluationRepository.findAllByOrderByEvaluatedAtDesc(page);
        }
        return rows.stream().map(this::toResponse).toList();
    }

    public RuleEvaluationResponse toResponse(RuleEvaluation eval) {
        return new RuleEvaluationResponse(
                eval.getId(),
                eval.getRuleId(),
                eval.getRuleName(),
                eval.getDeviceId(),
                eval.getEventId(),
                eval.getIncidentId(),
                eval.getOutcome(),
                eval.getReason(),
                eval.getEvaluatedAt()
        );
    }

    private boolean matchesScope(Rule rule, DeviceEvent event) {
        if (rule.getTargetDeviceId() != null && !rule.getTargetDeviceId().equals(event.getDeviceId())) {
            return false;
        }
        if (rule.getEventType() != null && !rule.getEventType().equalsIgnoreCase(event.getEventType())) {
            return false;
        }
        return true;
    }

    private void evaluateSingleRule(Rule rule, DeviceEvent event, Map<String, Object> payload) {
        try {
            if (rule.getRuleType() == RuleType.EVENT_TYPE) {
                String title = rule.getName() + " on " + event.getDeviceId();
                String summary = "Device " + event.getDeviceId() + " reported event type '" + event.getEventType()
                        + "'" + (event.isOutOfOrder() ? " [OUT_OF_ORDER]" : "")
                        + (event.isDelayed() ? " [DELAYED]" : "")
                        + " payload=" + event.getPayloadJson();
                IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                        rule, event.getDeviceId(), event.getEventId(), title, summary, event.getOccurredAt());
                recordEvaluation(rule, event.getDeviceId(), event.getEventId(),
                        result.incident() != null ? result.incident().getId() : null,
                        result.outcome(), result.reason());
                return;
            }

            if (rule.getRuleType() == RuleType.THRESHOLD) {
                String field = rule.getPayloadField();
                Double actual = extractNumericField(payload, field);
                if (actual == null) {
                    recordEvaluation(rule, event.getDeviceId(), event.getEventId(), null,
                            EvaluationOutcome.FIELD_MISSING,
                            "Numeric payload field '" + field + "' missing or non-numeric in event payload");
                    return;
                }

                boolean matched = rule.getOperator().evaluate(actual, rule.getThresholdValue());
                if (!matched) {
                    recordEvaluation(rule, event.getDeviceId(), event.getEventId(), null,
                            EvaluationOutcome.CONDITION_NOT_MET,
                            field + "=" + actual + " did not satisfy " + rule.getOperator() + " " + rule.getThresholdValue());
                    return;
                }

                String title = rule.getName() + " on " + event.getDeviceId() + " (" + field + "=" + actual + ")";
                String summary = "Threshold breached: " + field + "=" + actual + " " + rule.getOperator()
                        + " " + rule.getThresholdValue()
                        + (event.isOutOfOrder() ? " [OUT_OF_ORDER]" : "")
                        + (event.isDelayed() ? " [DELAYED]" : "");
                IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                        rule, event.getDeviceId(), event.getEventId(), title, summary, event.getOccurredAt());
                recordEvaluation(rule, event.getDeviceId(), event.getEventId(),
                        result.incident() != null ? result.incident().getId() : null,
                        result.outcome(),
                        field + "=" + actual + " satisfied " + rule.getOperator() + " " + rule.getThresholdValue()
                                + " -> " + result.reason());
            }
        } catch (Exception ex) {
            recordEvaluation(rule, event.getDeviceId(), event.getEventId(), null,
                    EvaluationOutcome.ERROR, "Rule evaluation error: " + ex.getMessage());
        }
    }

    private Double extractNumericField(Map<String, Object> payload, String field) {
        if (payload == null || field == null) {
            return null;
        }
        Object current = payload;
        for (String part : field.split("\\.")) {
            if (current instanceof Map<?, ?> map) {
                current = map.get(part);
            } else {
                return null;
            }
        }
        if (current instanceof Number number) {
            return number.doubleValue();
        }
        if (current instanceof String str) {
            try {
                return Double.parseDouble(str.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}

