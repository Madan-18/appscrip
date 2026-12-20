package com.appscrip.ops.dto.response;

public record OperationalStatsResponse(
        long totalDevices,
        long onlineDevices,
        long offlineDevices,
        long unknownDevices,
        long totalEvents,
        long eventsLastMinute,
        long duplicateEventsRejected,
        long invalidEventsRejected,
        long rateLimitedRequests,
        long outOfOrderEvents,
        long pendingEvents,
        long processingEvents,
        long failedEvents,
        long deadLetterEvents,
        int activeQueueDepth,
        long openIncidents,
        long acknowledgedIncidents,
        long resolvedIncidents,
        long activeRules,
        long pendingNotifications,
        long retryingNotifications,
        long deadLetterNotifications,
        long sentNotifications,
        boolean notificationOutageSimulated,
        int activeSseClients
) {
}

