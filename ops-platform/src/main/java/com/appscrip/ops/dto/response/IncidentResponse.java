package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.IncidentState;

import java.time.Instant;

public record IncidentResponse(
        Long id,
        Long ruleId,
        String ruleName,
        String deviceId,
        String title,
        String summary,
        IncidentSeverity severity,
        IncidentState state,
        long occurrenceCount,
        String triggeringEventId,
        Instant openedAt,
        Instant lastTriggeredAt,
        Instant acknowledgedAt,
        String acknowledgedBy,
        Instant resolvedAt,
        String resolvedBy,
        String resolutionNote
) {
}

