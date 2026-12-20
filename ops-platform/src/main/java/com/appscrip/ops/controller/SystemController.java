package com.appscrip.ops.controller;

import com.appscrip.ops.dto.response.ActivityLogResponse;
import com.appscrip.ops.dto.response.NotificationResponse;
import com.appscrip.ops.dto.response.OperationalStatsResponse;
import com.appscrip.ops.dto.response.RuleEvaluationResponse;
import com.appscrip.ops.service.ActivityLogService;
import com.appscrip.ops.service.NotificationClient;
import com.appscrip.ops.service.NotificationOutboxService;
import com.appscrip.ops.service.RuleEngineService;
import com.appscrip.ops.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class SystemController {

    private final StatsService statsService;
    private final ActivityLogService activityLogService;
    private final RuleEngineService ruleEngineService;
    private final NotificationOutboxService notificationOutboxService;
    private final NotificationClient notificationClient;

    public SystemController(StatsService statsService,
                            ActivityLogService activityLogService,
                            RuleEngineService ruleEngineService,
                            NotificationOutboxService notificationOutboxService,
                            NotificationClient notificationClient) {
        this.statsService = statsService;
        this.activityLogService = activityLogService;
        this.ruleEngineService = ruleEngineService;
        this.notificationOutboxService = notificationOutboxService;
        this.notificationClient = notificationClient;
    }

    @GetMapping("/stats")
    public OperationalStatsResponse getStats() {
        return statsService.getStats();
    }

    @GetMapping("/activity")
    public List<ActivityLogResponse> getActivity(@RequestParam(defaultValue = "50") int limit) {
        return activityLogService.getRecent(limit);
    }

    @GetMapping("/evaluations")
    public List<RuleEvaluationResponse> getEvaluations(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String eventId,
            @RequestParam(required = false) Long ruleId,
            @RequestParam(defaultValue = "50") int limit) {
        return ruleEngineService.listRecent(deviceId, eventId, ruleId, limit);
    }

    @GetMapping("/notifications")
    public List<NotificationResponse> getNotifications(@RequestParam(defaultValue = "50") int limit) {
        return notificationOutboxService.listRecent(limit);
    }

    @PostMapping("/notifications/{id}/retry")
    public NotificationResponse retryNotification(@PathVariable Long id) {
        return notificationOutboxService.retryNow(id);
    }

    @PostMapping("/notifications/simulate-outage")
    public Map<String, Object> setSimulatedOutage(@RequestParam boolean enabled) {
        notificationClient.setOutageSimulated(enabled);
        activityLogService.record("NOTIFICATION", enabled ? "WARN" : "INFO", null, null,
                "Simulated notification outage turned " + (enabled ? "ON" : "OFF"));
        return Map.of("notificationOutageSimulated", notificationClient.isOutageSimulated());
    }
}
