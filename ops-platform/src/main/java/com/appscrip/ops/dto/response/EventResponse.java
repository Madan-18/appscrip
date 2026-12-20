package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.EventProcessingStatus;

import java.time.Instant;
import java.util.Map;

public record EventResponse(
        Long id,
        String eventId,
        String deviceId,
        String type,
        Instant occurredAt,
        Instant receivedAt,
        Long sequenceNumber,
        Map<String, Object> payload,
        boolean outOfOrder,
        boolean delayed,
        EventProcessingStatus processingStatus,
        int retryCount,
        String lastError,
        Instant processedAt
) {}
