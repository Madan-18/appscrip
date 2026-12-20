package com.appscrip.ops.dto.request;

import jakarta.validation.constraints.Size;

public record IncidentActionRequest(
        @Size(max = 120, message = "operator must not exceed 120 characters")
        String operator,

        @Size(max = 1000, message = "note must not exceed 1000 characters")
        String note
) {}
