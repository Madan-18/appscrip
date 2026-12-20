package com.appscrip.ops.dto.response;

import com.appscrip.ops.domain.enums.DeviceStatus;

import java.time.Instant;
import java.util.Map;

public record DeviceResponse(
        String deviceId,
        String name,
        String location,
        String deviceType,
        DeviceStatus status,
        Instant registeredAt,
        Instant lastSeenAt,
        Instant lastEventAt,
        Long lastSequenceNumber,
        String lastEventType,
        long totalEvents,
        int heartbeatTimeoutSeconds,
        Map<String, Object> metadata
) {
}

