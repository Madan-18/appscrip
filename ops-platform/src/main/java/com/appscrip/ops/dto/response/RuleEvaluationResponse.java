package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.EvaluationOutcome;

import java.time.Instant;

public record RuleEvaluationResponse(
        Long id,
        Long ruleId,
        String ruleName,
        String deviceId,
        String eventId,
        Long incidentId,
        EvaluationOutcome outcome,
        String reason,
        Instant evaluatedAt
) {}
