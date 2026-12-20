package com.appscrip.ops.dto.request;

import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record RuleUpdateRequest(
        @Size(max = 200)
        String name,

        @Size(max = 500)
        String description,

        IncidentSeverity severity,

        @Size(max = 100)
        String eventType,

        @Size(max = 128)
        String targetDeviceId,

        @Size(max = 120)
        String payloadField,

        ComparisonOperator operator,

        Double thresholdValue,

        @Min(value = 5)
        Integer timeoutSeconds,

        @Min(value = 0)
        Integer cooldownSeconds,

        @Size(max = 120)
        String notifyChannel,

        Boolean enabled
) {
}

