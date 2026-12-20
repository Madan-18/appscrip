package com.appscrip.ops.dto.request;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.Map;

public record BatchEventIngestRequest(
        @NotEmpty(message = "events list must not be empty")
        List<Map<String, Object>> events
) {}
