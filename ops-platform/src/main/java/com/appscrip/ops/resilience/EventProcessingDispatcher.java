package com.appscrip.ops.resilience;

import com.appscrip.ops.service.EventProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

@Component
public class EventProcessingDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EventProcessingDispatcher.class);

    private final ThreadPoolTaskExecutor executor;
    private final EventProcessingService processingService;
    private final AtomicLong deferredDueToBackpressure = new AtomicLong();

    public EventProcessingDispatcher(@Qualifier("eventProcessorExecutor") ThreadPoolTaskExecutor executor,
                                     EventProcessingService processingService) {
        this.executor = executor;
        this.processingService = processingService;
    }

    public boolean dispatch(Long eventDbId) {
        try {
            executor.execute(() -> processingService.processEventById(eventDbId));
            return true;
        } catch (TaskRejectedException ex) {
            deferredDueToBackpressure.incrementAndGet();
            log.warn("Processing queue saturated; eventDbId={} remains PENDING in DB for recovery sweep", eventDbId);
            return false;
        }
    }

    public int getQueueDepth() { return executor.getThreadPoolExecutor().getQueue().size(); }
    public int getActiveWorkers() { return executor.getActiveCount(); }
    public long getDeferredCount() { return deferredDueToBackpressure.get(); }
}
