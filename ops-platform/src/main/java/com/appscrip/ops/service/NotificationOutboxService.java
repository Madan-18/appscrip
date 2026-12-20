package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.NotificationOutbox;
import com.appscrip.ops.dto.response.NotificationResponse;
import com.appscrip.ops.exception.ResourceNotFoundException;
import com.appscrip.ops.repository.NotificationOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class NotificationOutboxService {

    private static final Logger log = LoggerFactory.getLogger(NotificationOutboxService.class);

    private final NotificationOutboxRepository outboxRepository;
    private final NotificationClient notificationClient;
    private final ActivityLogService activityLogService;
    private final OpsProperties properties;
    private final ObjectMapper objectMapper;

    public NotificationOutboxService(NotificationOutboxRepository outboxRepository,
                                     NotificationClient notificationClient,
                                     ActivityLogService activityLogService,
                                     OpsProperties properties,
                                     ObjectMapper objectMapper) {
        this.outboxRepository = outboxRepository;
        this.notificationClient = notificationClient;
        this.activityLogService = activityLogService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public NotificationOutbox enqueueIncidentNotification(Incident incident, String channel) {
        if (!properties.getNotifications().isEnabled()) {
            return null;
        }
        String resolvedChannel = (channel == null || channel.isBlank()) ? "ops-oncall" : channel.trim();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("incidentId", incident.getId());
        payload.put("deviceId", incident.getDeviceId());
        payload.put("ruleId", incident.getRuleId());
        payload.put("ruleName", incident.getRuleName());
        payload.put("severity", incident.getSeverity().name());
        payload.put("state", incident.getState().name());
        payload.put("title", incident.getTitle());
        payload.put("summary", incident.getSummary());
        payload.put("openedAt", incident.getOpenedAt().toString());

        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            json = "{\"incidentId\":" + incident.getId() + ",\"title\":\"Incident triggered\"}";
        }

        NotificationOutbox outbox = new NotificationOutbox();
        outbox.setIncidentId(incident.getId());
        outbox.setChannel(resolvedChannel);
        outbox.setPayloadJson(json);
        outbox.setStatus(NotificationStatus.PENDING);
        outbox.setAttemptCount(0);
        outbox.setNextRetryAt(Instant.now());
        outbox.setCreatedAt(Instant.now());
        return outboxRepository.save(outbox);
    }

    @Transactional
    public int dispatchPendingBatch(int batchSize) {
        Instant now = Instant.now();
        List<NotificationOutbox> ready = outboxRepository.findReadyForDispatch(
                List.of(NotificationStatus.PENDING, NotificationStatus.RETRYING),
                now,
                PageRequest.of(0, batchSize));

        int sentCount = 0;
        for (NotificationOutbox item : ready) {
            if (attemptSend(item, now)) {
                sentCount++;
            }
        }
        return sentCount;
    }

    @Transactional
    public NotificationResponse retryNow(Long outboxId) {
        NotificationOutbox item = outboxRepository.findById(outboxId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification outbox item not found: " + outboxId));
        item.setStatus(NotificationStatus.PENDING);
        item.setAttemptCount(0);
        item.setNextRetryAt(Instant.now());
        item.setLastError(null);
        NotificationOutbox saved = outboxRepository.save(item);
        activityLogService.record("NOTIFICATION", "INFO", null, saved.getIncidentId(),
                "Manual retry queued for notification #" + saved.getId());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> listRecent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return outboxRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, safeLimit))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> listByIncident(Long incidentId) {
        return outboxRepository.findByIncidentIdOrderByCreatedAtDesc(incidentId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public NotificationResponse toResponse(NotificationOutbox item) {
        return new NotificationResponse(
                item.getId(),
                item.getIncidentId(),
                item.getChannel(),
                item.getPayloadJson(),
                item.getStatus(),
                item.getAttemptCount(),
                item.getNextRetryAt(),
                item.getLastError(),
                item.getCreatedAt(),
                item.getSentAt()
        );
    }

    private boolean attemptSend(NotificationOutbox item, Instant now) {
        int attempts = item.getAttemptCount() + 1;
        item.setAttemptCount(attempts);
        try {
            notificationClient.send(item);
            item.setStatus(NotificationStatus.SENT);
            item.setSentAt(now);
            item.setNextRetryAt(null);
            item.setLastError(null);
            outboxRepository.save(item);
            return true;
        } catch (Exception ex) {
            int maxRetries = properties.getNotifications().getMaxRetries();
            String errorMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            item.setLastError(errorMsg);
            if (attempts >= maxRetries) {
                item.setStatus(NotificationStatus.DEAD_LETTER);
                item.setNextRetryAt(null);
                log.error("Notification outbox id={} moved to DEAD_LETTER after {} attempts: {}",
                        item.getId(), attempts, errorMsg);
                activityLogService.record("NOTIFICATION", "ERROR", null, item.getIncidentId(),
                        "Notification #" + item.getId() + " moved to DEAD_LETTER after " + attempts
                                + " attempts: " + errorMsg);
            } else {
                long delaySeconds = computeBackoffSeconds(attempts);
                item.setStatus(NotificationStatus.RETRYING);
                item.setNextRetryAt(now.plusSeconds(delaySeconds));
                log.warn("Notification outbox id={} failed attempt {}/{} (retry in {}s): {}",
                        item.getId(), attempts, maxRetries, delaySeconds, errorMsg);
            }
            outboxRepository.save(item);
            return false;
        }
    }

    private long computeBackoffSeconds(int attempt) {
        long base = Math.max(1, properties.getNotifications().getRetryBaseDelaySeconds());
        long multiplier = 1L << Math.min(attempt - 1, 6);
        return Math.min(base * multiplier, 300L);
    }
}

