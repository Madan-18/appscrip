package com.appscrip.ops.dto.response;

import java.util.List;

public record BatchEventIngestResponse(
        int totalReceived,
        int acceptedCount,
        int duplicateCount,
        int rejectedCount,
        List<EventIngestResponse> results
) {}
