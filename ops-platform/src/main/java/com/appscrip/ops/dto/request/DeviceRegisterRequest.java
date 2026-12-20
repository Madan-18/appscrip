package com.appscrip.ops.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record DeviceRegisterRequest(
        @NotBlank(message = "deviceId is required")
        @Size(max = 128, message = "deviceId must not exceed 128 characters")
        String deviceId,

        @NotBlank(message = "name is required")
        @Size(max = 200, message = "name must not exceed 200 characters")
        String name,

        @NotBlank(message = "location is required")
        @Size(max = 200, message = "location must not exceed 200 characters")
        String location,

        @Size(max = 100, message = "deviceType must not exceed 100 characters")
        String deviceType,

        @Min(value = 5, message = "heartbeatTimeoutSeconds must be at least 5")
        Integer heartbeatTimeoutSeconds,

        Map<String, Object> metadata
) {
}

