package com.appscrip.ops.health;

import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.repository.NotificationOutboxRepository;
import com.appscrip.ops.resilience.EventProcessingDispatcher;
import com.appscrip.ops.service.NotificationClient;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class OpsPlatformHealthIndicator implements HealthIndicator {

    private final DeviceEventRepository eventRepository;
    private final NotificationOutboxRepository outboxRepository;
    private final EventProcessingDispatcher dispatcher;
    private final NotificationClient notificationClient;

    public OpsPlatformHealthIndicator(DeviceEventRepository eventRepository,
                                      NotificationOutboxRepository outboxRepository,
                                      EventProcessingDispatcher dispatcher,
                                      NotificationClient notificationClient) {
        this.eventRepository = eventRepository;
        this.outboxRepository = outboxRepository;
        this.dispatcher = dispatcher;
        this.notificationClient = notificationClient;
    }

    @Override
    public Health health() {
        long pendingEvents = eventRepository.countByProcessingStatus(EventProcessingStatus.PENDING);
        long dlqEvents = eventRepository.countByProcessingStatus(EventProcessingStatus.DEAD_LETTER);
        long dlqNotifications = outboxRepository.countByStatus(NotificationStatus.DEAD_LETTER);
        int queueDepth = dispatcher.getQueueDepth();
        boolean degraded = dlqEvents > 0 || dlqNotifications > 0 || notificationClient.isOutageSimulated();

        Health.Builder builder = degraded ? Health.status("DEGRADED") : Health.up();
        return builder
                .withDetail("queueDepth", queueDepth)
                .withDetail("activeWorkers", dispatcher.getActiveWorkers())
                .withDetail("deferredBackpressureCount", dispatcher.getDeferredCount())
                .withDetail("pendingEvents", pendingEvents)
                .withDetail("deadLetterEvents", dlqEvents)
                .withDetail("deadLetterNotifications", dlqNotifications)
                .withDetail("notificationOutageSimulated", notificationClient.isOutageSimulated())
                .build();
    }
}

