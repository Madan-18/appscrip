package com.appscrip.ops.domain.model;

import com.appscrip.ops.domain.enums.EvaluationOutcome;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "rule_evaluations", indexes = {
        @Index(name = "idx_eval_evaluated_at", columnList = "evaluated_at"),
        @Index(name = "idx_eval_device", columnList = "device_id"),
        @Index(name = "idx_eval_event", columnList = "event_id"),
        @Index(name = "idx_eval_rule", columnList = "rule_id")
})
public class RuleEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_id", nullable = false)
    private Long ruleId;

    @Column(name = "rule_name", length = 200, nullable = false)
    private String ruleName;

    @Column(name = "device_id", length = 128, nullable = false)
    private String deviceId;

    @Column(name = "event_id", length = 128)
    private String eventId;

    @Column(name = "incident_id")
    private Long incidentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", length = 40, nullable = false)
    private EvaluationOutcome outcome;

    @Column(name = "reason", length = 1000, nullable = false)
    private String reason;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    public RuleEvaluation() {
    }

    public RuleEvaluation(Long ruleId, String ruleName, String deviceId, String eventId,
                          Long incidentId, EvaluationOutcome outcome, String reason) {
        this.ruleId = ruleId;
        this.ruleName = ruleName;
        this.deviceId = deviceId;
        this.eventId = eventId;
        this.incidentId = incidentId;
        this.outcome = outcome;
        this.reason = reason;
        this.evaluatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRuleId() {
        return ruleId;
    }

    public void setRuleId(Long ruleId) {
        this.ruleId = ruleId;
    }

    public String getRuleName() {
        return ruleName;
    }

    public void setRuleName(String ruleName) {
        this.ruleName = ruleName;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public Long getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(Long incidentId) {
        this.incidentId = incidentId;
    }

    public EvaluationOutcome getOutcome() {
        return outcome;
    }

    public void setOutcome(EvaluationOutcome outcome) {
        this.outcome = outcome;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }
}

