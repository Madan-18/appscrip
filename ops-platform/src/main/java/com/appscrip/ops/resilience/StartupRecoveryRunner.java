package com.appscrip.ops.resilience;

import com.appscrip.ops.service.ActivityLogService;
import com.appscrip.ops.service.EventProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Ensures durability across application/worker restarts: any events left mid-flight
 * in PROCESSING state are reset to PENDING for safe idempotent replay.
 */
@Component
public class StartupRecoveryRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupRecoveryRunner.class);

    private final EventProcessingService processingService;
    private final ActivityLogService activityLogService;

    public StartupRecoveryRunner(EventProcessingService processingService,
                                 ActivityLogService activityLogService) {
        this.processingService = processingService;
        this.activityLogService = activityLogService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        int resetCount = processingService.resetAllInFlightOnStartup();
        if (resetCount > 0) {
            log.warn("Startup recovery reset {} interrupted PROCESSING event(s) back to PENDING", resetCount);
            activityLogService.record("SYSTEM", "WARN", null, null,
                    "Startup recovery reset " + resetCount + " interrupted PROCESSING event(s) for replay");
        } else {
            log.info("Startup recovery complete: no interrupted in-flight events found");
        }
    }
}

