package com.appscrip.ops.dto.request;

import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RuleCreateRequest(
        @NotBlank(message = "name is required")
        @Size(max = 200, message = "name must not exceed 200 characters")
        String name,

        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @NotNull(message = "ruleType is required")
        RuleType ruleType,

        IncidentSeverity severity,

        @Size(max = 100)
        String eventType,

        @Size(max = 128)
        String targetDeviceId,

        @Size(max = 120)
        String payloadField,

        ComparisonOperator operator,

        Double thresholdValue,

        @Min(value = 5, message = "timeoutSeconds must be at least 5")
        Integer timeoutSeconds,

        @Min(value = 0, message = "cooldownSeconds must be non-negative")
        Integer cooldownSeconds,

        @Size(max = 120)
        String notifyChannel,

        Boolean enabled
) {
}

