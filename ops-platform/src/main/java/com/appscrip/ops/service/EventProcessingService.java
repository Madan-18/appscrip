package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.repository.DeviceEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class EventProcessingService {

    private static final Logger log = LoggerFactory.getLogger(EventProcessingService.class);

    private final DeviceEventRepository eventRepository;
    private final RuleEngineService ruleEngineService;
    private final ActivityLogService activityLogService;
    private final OpsProperties properties;

    public EventProcessingService(DeviceEventRepository eventRepository,
                                  RuleEngineService ruleEngineService,
                                  ActivityLogService activityLogService,
                                  OpsProperties properties) {
        this.eventRepository = eventRepository;
        this.ruleEngineService = ruleEngineService;
        this.activityLogService = activityLogService;
        this.properties = properties;
    }

    /**
     * Processes a persisted event with retry tracking and dead-lettering on exhausted attempts.
     * Safe to invoke from worker threads or the recovery sweeper.
     */
    @Transactional
    public boolean processEventById(Long eventDbId) {
        DeviceEvent event = eventRepository.findById(eventDbId).orElse(null);
        if (event == null) {
            return false;
        }
        if (event.getProcessingStatus() == EventProcessingStatus.PROCESSED
                || event.getProcessingStatus() == EventProcessingStatus.DEAD_LETTER) {
            return false;
        }

        Instant now = Instant.now();
        event.setProcessingStatus(EventProcessingStatus.PROCESSING);
        event.setProcessingStartedAt(now);
        eventRepository.save(event);

        MDC.put("eventId", event.getEventId());
        MDC.put("deviceId", event.getDeviceId());
        if (event.getCorrelationId() != null) {
            MDC.put("correlationId", event.getCorrelationId());
        }

        try {
            ruleEngineService.evaluateEvent(event);
            event.setProcessingStatus(EventProcessingStatus.PROCESSED);
            event.setProcessedAt(Instant.now());
            event.setNextRetryAt(null);
            event.setLastError(null);
            eventRepository.save(event);
            return true;
        } catch (Exception ex) {
            handleProcessingFailure(event, ex, now);
            return false;
        } finally {
            MDC.remove("eventId");
            MDC.remove("deviceId");
            MDC.remove("correlationId");
        }
    }

    @Transactional
    public int recoverStuckEvents() {
        Instant now = Instant.now();
        int timeoutSeconds = Math.max(10, properties.getProcessing().getStuckProcessingTimeoutSeconds());
        Instant cutoff = now.minusSeconds(timeoutSeconds);

        List<DeviceEvent> stuck = eventRepository.findStuckInProcessing(
                EventProcessingStatus.PROCESSING,
                cutoff,
                PageRequest.of(0, properties.getProcessing().getRecoveryBatchSize()));

        for (DeviceEvent event : stuck) {
            event.setProcessingStatus(EventProcessingStatus.PENDING);
            event.setProcessingStartedAt(null);
            event.setNextRetryAt(now);
            event.setLastError("Recovered from stuck PROCESSING state after " + timeoutSeconds + "s timeout");
            eventRepository.save(event);
            log.warn("Recovered stuck event id={} eventId={} deviceId={}",
                    event.getId(), event.getEventId(), event.getDeviceId());
        }
        return stuck.size();
    }

    @Transactional(readOnly = true)
    public List<Long> findReadyEventIds(int batchSize) {
        return eventRepository.findReadyForProcessing(
                        List.of(EventProcessingStatus.PENDING, EventProcessingStatus.FAILED),
                        Instant.now(),
                        PageRequest.of(0, batchSize))
                .stream()
                .map(DeviceEvent::getId)
                .toList();
    }

    @Transactional
    public int resetAllInFlightOnStartup() {
        return eventRepository.resetProcessingStatus(
                EventProcessingStatus.PROCESSING,
                EventProcessingStatus.PENDING,
                Instant.now());
    }

    private void handleProcessingFailure(DeviceEvent event, Exception ex, Instant now) {
        int retries = event.getRetryCount() + 1;
        int maxRetries = Math.max(1, properties.getProcessing().getMaxRetries());
        String errorMessage = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();

        event.setRetryCount(retries);
        event.setLastError(errorMessage);
        event.setProcessingStartedAt(null);

        if (retries >= maxRetries) {
            event.setProcessingStatus(EventProcessingStatus.DEAD_LETTER);
            event.setNextRetryAt(null);
            eventRepository.save(event);
            log.error("Event {} from device {} moved to DEAD_LETTER after {} attempts: {}",
                    event.getEventId(), event.getDeviceId(), retries, errorMessage);
            activityLogService.record("PIPELINE", "ERROR", event.getDeviceId(), null,
                    "Event " + event.getEventId() + " moved to DEAD_LETTER after " + retries
                            + " failed attempts: " + errorMessage);
        } else {
            long delaySeconds = computeBackoffSeconds(retries);
            event.setProcessingStatus(EventProcessingStatus.FAILED);
            event.setNextRetryAt(now.plusSeconds(delaySeconds));
            eventRepository.save(event);
            log.warn("Event {} processing failed (attempt {}/{}, retry in {}s): {}",
                    event.getEventId(), retries, maxRetries, delaySeconds, errorMessage);
        }
    }

    private long computeBackoffSeconds(int attempt) {
        long base = Math.max(1, properties.getProcessing().getRetryBaseDelaySeconds());
        long multiplier = 1L << Math.min(attempt - 1, 6);
        return Math.min(base * multiplier, 300L);
    }
}

