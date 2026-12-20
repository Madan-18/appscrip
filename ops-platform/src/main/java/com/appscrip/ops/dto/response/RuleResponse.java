package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;

import java.time.Instant;

public record RuleResponse(
        Long id,
        String name,
        String description,
        RuleType ruleType,
        IncidentSeverity severity,
        String eventType,
        String targetDeviceId,
        String payloadField,
        ComparisonOperator operator,
        Double thresholdValue,
        Integer timeoutSeconds,
        int cooldownSeconds,
        String notifyChannel,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt
) {
}

