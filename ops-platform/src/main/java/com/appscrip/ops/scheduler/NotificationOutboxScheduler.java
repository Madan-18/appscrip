package com.appscrip.ops.scheduler;

import com.appscrip.ops.service.NotificationOutboxService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationOutboxScheduler {

    private static final int BATCH_SIZE = 50;

    private final NotificationOutboxService outboxService;

    public NotificationOutboxScheduler(NotificationOutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Scheduled(fixedDelayString = "${ops.notifications.dispatch-interval-ms:5000}", initialDelay = 4000)
    public void dispatchOutbox() {
        outboxService.dispatchPendingBatch(BATCH_SIZE);
    }
}

