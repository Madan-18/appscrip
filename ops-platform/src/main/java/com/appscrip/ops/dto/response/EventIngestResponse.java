package com.appscrip.ops.dto.response;

import java.time.Instant;

public record EventIngestResponse(
        String eventId,
        String deviceId,
        String status,
        boolean duplicate,
        boolean outOfOrder,
        boolean delayed,
        boolean queued,
        Instant receivedAt,
        String message
) {}
