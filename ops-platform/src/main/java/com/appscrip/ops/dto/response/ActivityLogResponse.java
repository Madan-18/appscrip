package com.appscrip.ops.dto.response;

import java.time.Instant;

public record ActivityLogResponse(
        Long id,
        String category,
        String level,
        String deviceId,
        Long incidentId,
        String message,
        Instant createdAt
) {}
