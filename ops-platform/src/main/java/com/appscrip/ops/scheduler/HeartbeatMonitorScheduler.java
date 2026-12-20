package com.appscrip.ops.scheduler;

import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.Device;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.repository.DeviceRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.appscrip.ops.service.DeviceService;
import com.appscrip.ops.service.IncidentService;
import com.appscrip.ops.service.RuleEngineService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Periodically inspects device lastSeenAt timestamps to detect silent/offline devices
 * and trigger HEARTBEAT_TIMEOUT rules with incident deduplication.
 */
@Component
public class HeartbeatMonitorScheduler {

    private static final Logger log = LoggerFactory.getLogger(HeartbeatMonitorScheduler.class);

    private final DeviceRepository deviceRepository;
    private final RuleRepository ruleRepository;
    private final DeviceService deviceService;
    private final IncidentService incidentService;
    private final RuleEngineService ruleEngineService;

    public HeartbeatMonitorScheduler(DeviceRepository deviceRepository,
                                     RuleRepository ruleRepository,
                                     DeviceService deviceService,
                                     IncidentService incidentService,
                                     RuleEngineService ruleEngineService) {
        this.deviceRepository = deviceRepository;
        this.ruleRepository = ruleRepository;
        this.deviceService = deviceService;
        this.incidentService = incidentService;
        this.ruleEngineService = ruleEngineService;
    }

    @Scheduled(fixedDelayString = "${ops.heartbeat.check-interval-ms:10000}", initialDelay = 8000)
    public void checkHeartbeats() {
        Instant now = Instant.now();
        List<Device> devices = deviceRepository.findAll();
        List<Rule> timeoutRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.HEARTBEAT_TIMEOUT);

        for (Device device : devices) {
            if (device.getLastSeenAt() == null) {
                continue;
            }
            long silentSeconds = Duration.between(device.getLastSeenAt(), now).getSeconds();

            // Update device status to OFFLINE when device exceeds its own heartbeat timeout.
            if (device.getStatus() == DeviceStatus.ONLINE && silentSeconds > device.getHeartbeatTimeoutSeconds()) {
                log.warn("Device {} silent for {}s (timeout={}s); marking OFFLINE",
                        device.getDeviceId(), silentSeconds, device.getHeartbeatTimeoutSeconds());
                deviceService.markOffline(device,
                        "No events received for " + silentSeconds + "s (threshold="
                                + device.getHeartbeatTimeoutSeconds() + "s); marked OFFLINE");
            }

            // Evaluate configurable HEARTBEAT_TIMEOUT rules.
            for (Rule rule : timeoutRules) {
                if (rule.getTargetDeviceId() != null && !rule.getTargetDeviceId().equals(device.getDeviceId())) {
                    continue;
                }
                int ruleTimeout = rule.getTimeoutSeconds() != null
                        ? rule.getTimeoutSeconds()
                        : device.getHeartbeatTimeoutSeconds();

                if (silentSeconds > ruleTimeout) {
                    String title = rule.getName() + ": " + device.getDeviceId() + " silent for " + silentSeconds + "s";
                    String summary = "Device " + device.getDeviceId() + " last reported at "
                            + device.getLastSeenAt() + " (" + silentSeconds + "s ago, rule timeout="
                            + ruleTimeout + "s)";
                    IncidentService.IncidentTriggerResult result = incidentService.triggerIncident(
                            rule, device.getDeviceId(), null, title, summary, now);
                    ruleEngineService.recordEvaluation(
                            rule, device.getDeviceId(), null,
                            result.incident() != null ? result.incident().getId() : null,
                            result.outcome(), result.reason());
                }
            }
        }
    }
}

