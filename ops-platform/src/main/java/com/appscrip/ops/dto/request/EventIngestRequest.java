package com.appscrip.ops.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;

public record EventIngestRequest(
        @NotBlank(message = "eventId is required for idempotency")
        @Size(max = 128, message = "eventId must not exceed 128 characters")
        String eventId,

        @NotBlank(message = "deviceId is required")
        @Size(max = 128, message = "deviceId must not exceed 128 characters")
        String deviceId,

        @NotBlank(message = "type is required")
        @Size(max = 100, message = "type must not exceed 100 characters")
        String type,

        @NotNull(message = "timestamp is required (ISO-8601 UTC)")
        Instant timestamp,

        Long sequenceNumber,

        @NotNull(message = "payload must be a JSON object")
        Map<String, Object> payload
) {
}

