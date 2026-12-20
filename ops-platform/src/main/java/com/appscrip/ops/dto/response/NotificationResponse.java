package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.NotificationStatus;

import java.time.Instant;

public record NotificationResponse(
        Long id,
        Long incidentId,
        String channel,
        String payloadJson,
        NotificationStatus status,
        int attemptCount,
        Instant nextRetryAt,
        String lastError,
        Instant createdAt,
        Instant sentAt
) {}
