package com.appscrip.ops.service;

import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.dto.response.OperationalStatsResponse;
import com.appscrip.ops.exception.GlobalExceptionHandler;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.repository.DeviceRepository;
import com.appscrip.ops.repository.IncidentRepository;
import com.appscrip.ops.repository.NotificationOutboxRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.appscrip.ops.resilience.EventProcessingDispatcher;
import com.appscrip.ops.resilience.IngestionRateLimiter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class StatsService {

    private final DeviceRepository deviceRepository;
    private final DeviceEventRepository eventRepository;
    private final IncidentRepository incidentRepository;
    private final RuleRepository ruleRepository;
    private final NotificationOutboxRepository outboxRepository;
    private final IngestionService ingestionService;
    private final IngestionRateLimiter rateLimiter;
    private final EventProcessingDispatcher dispatcher;
    private final NotificationClient notificationClient;
    private final RealtimeEventPublisher eventPublisher;
    private final GlobalExceptionHandler exceptionHandler;

    public StatsService(DeviceRepository deviceRepository,
                        DeviceEventRepository eventRepository,
                        IncidentRepository incidentRepository,
                        RuleRepository ruleRepository,
                        NotificationOutboxRepository outboxRepository,
                        IngestionService ingestionService,
                        IngestionRateLimiter rateLimiter,
                        EventProcessingDispatcher dispatcher,
                        NotificationClient notificationClient,
                        RealtimeEventPublisher eventPublisher,
                        GlobalExceptionHandler exceptionHandler) {
        this.deviceRepository = deviceRepository;
        this.eventRepository = eventRepository;
        this.incidentRepository = incidentRepository;
        this.ruleRepository = ruleRepository;
        this.outboxRepository = outboxRepository;
        this.ingestionService = ingestionService;
        this.rateLimiter = rateLimiter;
        this.dispatcher = dispatcher;
        this.notificationClient = notificationClient;
        this.eventPublisher = eventPublisher;
        this.exceptionHandler = exceptionHandler;
    }

    @Transactional(readOnly = true)
    public OperationalStatsResponse getStats() {
        Instant oneMinuteAgo = Instant.now().minusSeconds(60);
        return new OperationalStatsResponse(
                deviceRepository.count(),
                deviceRepository.countByStatus(DeviceStatus.ONLINE),
                deviceRepository.countByStatus(DeviceStatus.OFFLINE),
                deviceRepository.countByStatus(DeviceStatus.UNKNOWN),
                eventRepository.count(),
                eventRepository.countByReceivedAtAfter(oneMinuteAgo),
                ingestionService.getDuplicateRejectedCount(),
                exceptionHandler.getMalformedRequestCount() + ingestionService.getInvalidBatchItemCount(),
                rateLimiter.getRejectedCount(),
                eventRepository.countByOutOfOrderTrue(),
                eventRepository.countByProcessingStatus(EventProcessingStatus.PENDING),
                eventRepository.countByProcessingStatus(EventProcessingStatus.PROCESSING),
                eventRepository.countByProcessingStatus(EventProcessingStatus.FAILED),
                eventRepository.countByProcessingStatus(EventProcessingStatus.DEAD_LETTER),
                dispatcher.getQueueDepth(),
                incidentRepository.countByState(IncidentState.OPEN),
                incidentRepository.countByState(IncidentState.ACKNOWLEDGED),
                incidentRepository.countByState(IncidentState.RESOLVED),
                ruleRepository.findByEnabledTrue().size(),
                outboxRepository.countByStatus(NotificationStatus.PENDING),
                outboxRepository.countByStatus(NotificationStatus.RETRYING),
                outboxRepository.countByStatus(NotificationStatus.DEAD_LETTER),
                outboxRepository.countByStatus(NotificationStatus.SENT),
                notificationClient.isOutageSimulated(),
                eventPublisher.getActiveClientCount()
        );
    }
}

