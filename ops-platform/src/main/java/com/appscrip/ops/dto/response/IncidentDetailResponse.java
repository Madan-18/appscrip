package com.appscrip.ops.dto.response;

import java.util.List;

public record IncidentDetailResponse(
        IncidentResponse incident,
        List<EventResponse> associatedEvents,
        List<NotificationResponse> notifications
) {}
