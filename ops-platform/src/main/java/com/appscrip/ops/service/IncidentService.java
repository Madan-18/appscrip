package com.appscrip.ops.service;

import com.appscrip.ops.domain.enums.EvaluationOutcome;
import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.dto.request.IncidentActionRequest;
import com.appscrip.ops.dto.response.EventResponse;
import com.appscrip.ops.dto.response.IncidentDetailResponse;
import com.appscrip.ops.dto.response.IncidentResponse;
import com.appscrip.ops.dto.response.NotificationResponse;
import com.appscrip.ops.exception.InvalidStateTransitionException;
import com.appscrip.ops.exception.ResourceNotFoundException;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.repository.IncidentRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class IncidentService {

    private static final int MAX_ASSOCIATED_EVENTS_PER_INCIDENT = 50;
    private static final List<IncidentState> ACTIVE_STATES = List.of(IncidentState.OPEN, IncidentState.ACKNOWLEDGED);

    private final IncidentRepository incidentRepository;
    private final DeviceEventRepository eventRepository;
    private final NotificationOutboxService notificationOutboxService;
    private final ActivityLogService activityLogService;
    private final RealtimeEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public IncidentService(IncidentRepository incidentRepository,
                           DeviceEventRepository eventRepository,
                           NotificationOutboxService notificationOutboxService,
                           ActivityLogService activityLogService,
                           RealtimeEventPublisher eventPublisher,
                           ObjectMapper objectMapper) {
        this.incidentRepository = incidentRepository;
        this.eventRepository = eventRepository;
        this.notificationOutboxService = notificationOutboxService;
        this.activityLogService = activityLogService;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    public record IncidentTriggerResult(EvaluationOutcome outcome, Incident incident, String reason) {
    }

    /**
     * Opens a new incident or deduplicates into an existing active (OPEN/ACKNOWLEDGED) incident
     * sharing the same (ruleId, deviceId) dedup key. Respects cooldown after a recent RESOLVED incident.
     */
    @Transactional
    public IncidentTriggerResult triggerIncident(Rule rule, String deviceId, String eventId,
                                                 String title, String summary, Instant occurredAt) {
        String dedupKey = rule.getId() + "::" + deviceId;
        Instant now = Instant.now();
        Instant triggerTime = occurredAt != null ? occurredAt : now;

        Optional<Incident> activeOpt = incidentRepository
                .findFirstByDedupKeyAndStateInOrderByOpenedAtDesc(dedupKey, ACTIVE_STATES);

        if (activeOpt.isPresent()) {
            Incident existing = activeOpt.get();
            existing.setOccurrenceCount(existing.getOccurrenceCount() + 1);
            if (triggerTime.isAfter(existing.getLastTriggeredAt())) {
                existing.setLastTriggeredAt(triggerTime);
            }
            if (eventId != null && !existing.getAssociatedEventIds().contains(eventId)
                    && existing.getAssociatedEventIds().size() < MAX_ASSOCIATED_EVENTS_PER_INCIDENT) {
                existing.getAssociatedEventIds().add(eventId);
            }
            Incident saved = incidentRepository.save(existing);
            eventPublisher.publish("incident", toResponse(saved));
            return new IncidentTriggerResult(
                    EvaluationOutcome.DEDUPLICATED,
                    saved,
                    "Matched active " + saved.getState() + " incident #" + saved.getId()
                            + " (occurrenceCount=" + saved.getOccurrenceCount() + ")"
            );
        }

        if (rule.getCooldownSeconds() > 0) {
            Optional<Incident> lastResolvedOpt = incidentRepository
                    .findFirstByDedupKeyAndStateOrderByResolvedAtDesc(dedupKey, IncidentState.RESOLVED);
            if (lastResolvedOpt.isPresent() && lastResolvedOpt.get().getResolvedAt() != null) {
                long elapsedSeconds = Duration.between(lastResolvedOpt.get().getResolvedAt(), now).getSeconds();
                if (elapsedSeconds < rule.getCooldownSeconds()) {
                    long remaining = rule.getCooldownSeconds() - elapsedSeconds;
                    return new IncidentTriggerResult(
                            EvaluationOutcome.SKIPPED_COOLDOWN,
                            lastResolvedOpt.get(),
                            "Suppressed by cooldown window after incident #" + lastResolvedOpt.get().getId()
                                    + " resolved " + elapsedSeconds + "s ago (" + remaining + "s remaining)"
                    );
                }
            }
        }

        Incident incident = new Incident();
        incident.setRuleId(rule.getId());
        incident.setRuleName(rule.getName());
        incident.setDeviceId(deviceId);
        incident.setDedupKey(dedupKey);
        incident.setTitle(title);
        incident.setSummary(summary);
        incident.setSeverity(rule.getSeverity());
        incident.setState(IncidentState.OPEN);
        incident.setOccurrenceCount(1L);
        incident.setTriggeringEventId(eventId);
        incident.setOpenedAt(now);
        incident.setLastTriggeredAt(triggerTime);
        if (eventId != null) {
            incident.getAssociatedEventIds().add(eventId);
        }

        Incident saved = incidentRepository.save(incident);

        // Transactional Outbox: enqueue notification in the same DB transaction so external outages never lose alerts.
        notificationOutboxService.enqueueIncidentNotification(saved, rule.getNotifyChannel());

        activityLogService.record("INCIDENT",
                rule.getSeverity().name().equals("CRITICAL") ? "ERROR" : "WARN",
                deviceId, saved.getId(),
                "Opened " + saved.getSeverity() + " incident #" + saved.getId() + ": " + saved.getTitle());

        eventPublisher.publish("incident", toResponse(saved));
        return new IncidentTriggerResult(
                EvaluationOutcome.CREATED_INCIDENT,
                saved,
                "Created new " + saved.getSeverity() + " incident #" + saved.getId()
        );
    }

    @Transactional
    public IncidentResponse acknowledge(Long incidentId, IncidentActionRequest request) {
        Incident incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident not found: " + incidentId));

        if (incident.getState() == IncidentState.RESOLVED) {
            throw new InvalidStateTransitionException(
                    "Cannot acknowledge incident #" + incidentId + " because it is already RESOLVED");
        }
        if (incident.getState() == IncidentState.ACKNOWLEDGED) {
            return toResponse(incident);
        }

        String operator = (request != null && request.operator() != null && !request.operator().isBlank())
                ? request.operator().trim()
                : "operator";

        incident.setState(IncidentState.ACKNOWLEDGED);
        incident.setAcknowledgedAt(Instant.now());
        incident.setAcknowledgedBy(operator);
        Incident saved = incidentRepository.save(incident);

        activityLogService.record("INCIDENT", "INFO", saved.getDeviceId(), saved.getId(),
                "Incident #" + saved.getId() + " acknowledged by " + operator);
        IncidentResponse response = toResponse(saved);
        eventPublisher.publish("incident", response);
        return response;
    }

    @Transactional
    public IncidentResponse resolve(Long incidentId, IncidentActionRequest request) {
        Incident incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident not found: " + incidentId));

        if (incident.getState() == IncidentState.RESOLVED) {
            return toResponse(incident);
        }

        String operator = (request != null && request.operator() != null && !request.operator().isBlank())
                ? request.operator().trim()
                : "operator";
        String note = request != null ? request.note() : null;

        Instant now = Instant.now();
        if (incident.getAcknowledgedAt() == null) {
            incident.setAcknowledgedAt(now);
            incident.setAcknowledgedBy(operator);
        }
        incident.setState(IncidentState.RESOLVED);
        incident.setResolvedAt(now);
        incident.setResolvedBy(operator);
        incident.setResolutionNote(note);
        Incident saved = incidentRepository.save(incident);

        activityLogService.record("INCIDENT", "INFO", saved.getDeviceId(), saved.getId(),
                "Incident #" + saved.getId() + " resolved by " + operator
                        + (note != null && !note.isBlank() ? " (" + note + ")" : ""));
        IncidentResponse response = toResponse(saved);
        eventPublisher.publish("incident", response);
        return response;
    }

    @Transactional(readOnly = true)
    public List<IncidentResponse> list(IncidentState state, String deviceId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        PageRequest page = PageRequest.of(0, safeLimit);
        List<Incident> incidents;
        if (state != null) {
            incidents = incidentRepository.findByStateOrderByLastTriggeredAtDesc(state, page);
        } else if (deviceId != null && !deviceId.isBlank()) {
            incidents = incidentRepository.findByDeviceIdOrderByLastTriggeredAtDesc(deviceId.trim(), page);
        } else {
            incidents = incidentRepository.findAllByOrderByLastTriggeredAtDesc(page);
        }
        return incidents.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public IncidentDetailResponse getDetail(Long incidentId) {
        Incident incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident not found: " + incidentId));

        List<EventResponse> events = incident.getAssociatedEventIds().isEmpty()
                ? Collections.emptyList()
                : eventRepository.findByEventIdIn(incident.getAssociatedEventIds()).stream()
                        .sorted(Comparator.comparing(DeviceEvent::getOccurredAt).reversed())
                        .map(this::toEventResponse)
                        .toList();

        List<NotificationResponse> notifications = notificationOutboxService.listByIncident(incidentId);
        return new IncidentDetailResponse(toResponse(incident), events, notifications);
    }

    public IncidentResponse toResponse(Incident incident) {
        return new IncidentResponse(
                incident.getId(),
                incident.getRuleId(),
                incident.getRuleName(),
                incident.getDeviceId(),
                incident.getTitle(),
                incident.getSummary(),
                incident.getSeverity(),
                incident.getState(),
                incident.getOccurrenceCount(),
                incident.getTriggeringEventId(),
                incident.getOpenedAt(),
                incident.getLastTriggeredAt(),
                incident.getAcknowledgedAt(),
                incident.getAcknowledgedBy(),
                incident.getResolvedAt(),
                incident.getResolvedBy(),
                incident.getResolutionNote()
        );
    }

    private EventResponse toEventResponse(DeviceEvent e) {
        Map<String, Object> payload;
        try {
            payload = objectMapper.readValue(e.getPayloadJson(), new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            payload = Collections.emptyMap();
        }
        return new EventResponse(
                e.getId(),
                e.getEventId(),
                e.getDeviceId(),
                e.getEventType(),
                e.getOccurredAt(),
                e.getReceivedAt(),
                e.getSequenceNumber(),
                payload,
                e.isOutOfOrder(),
                e.isDelayed(),
                e.getProcessingStatus(),
                e.getRetryCount(),
                e.getLastError(),
                e.getProcessedAt()
        );
    }
}

