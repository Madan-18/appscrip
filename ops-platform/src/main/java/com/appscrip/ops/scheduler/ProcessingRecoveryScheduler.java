package com.appscrip.ops.scheduler;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.resilience.EventProcessingDispatcher;
import com.appscrip.ops.service.EventProcessingService;
import com.appscrip.ops.service.RealtimeEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Sweeps stuck PROCESSING rows and re-dispatches PENDING/FAILED events whose backoff elapsed.
 * Also sends periodic SSE heartbeat pings to detect stale dashboard connections.
 */
@Component
public class ProcessingRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(ProcessingRecoveryScheduler.class);

    private final EventProcessingService processingService;
    private final EventProcessingDispatcher dispatcher;
    private final RealtimeEventPublisher eventPublisher;
    private final OpsProperties properties;

    public ProcessingRecoveryScheduler(EventProcessingService processingService,
                                       EventProcessingDispatcher dispatcher,
                                       RealtimeEventPublisher eventPublisher,
                                       OpsProperties properties) {
        this.processingService = processingService;
        this.dispatcher = dispatcher;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${ops.processing.recovery-sweep-interval-ms:10000}", initialDelay = 5000)
    public void sweep() {
        int stuckRecovered = processingService.recoverStuckEvents();
        if (stuckRecovered > 0) {
            log.info("Recovery sweeper reset {} stuck event(s)", stuckRecovered);
        }

        List<Long> readyIds = processingService.findReadyEventIds(properties.getProcessing().getRecoveryBatchSize());
        int dispatched = 0;
        for (Long id : readyIds) {
            if (!dispatcher.dispatch(id)) {
                break; // Queue is still full; stop dispatching until next sweep.
            }
            dispatched++;
        }
        if (dispatched > 0) {
            log.debug("Recovery sweeper re-dispatched {} pending/failed event(s)", dispatched);
        }
    }

    @Scheduled(fixedRate = 15000, initialDelay = 15000)
    public void sendSseKeepAlive() {
        eventPublisher.sendPing();
    }
}

