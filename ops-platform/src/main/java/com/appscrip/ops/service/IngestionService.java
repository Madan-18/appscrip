package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.model.DeviceEvent;
import com.appscrip.ops.dto.request.BatchEventIngestRequest;
import com.appscrip.ops.dto.request.EventIngestRequest;
import com.appscrip.ops.dto.response.BatchEventIngestResponse;
import com.appscrip.ops.dto.response.EventIngestResponse;
import com.appscrip.ops.dto.response.EventResponse;
import com.appscrip.ops.exception.RateLimitExceededException;
import com.appscrip.ops.repository.DeviceEventRepository;
import com.appscrip.ops.resilience.EventProcessingDispatcher;
import com.appscrip.ops.resilience.IngestionRateLimiter;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final DeviceEventRepository eventRepository;
    private final DeviceService deviceService;
    private final EventProcessingDispatcher dispatcher;
    private final IngestionRateLimiter rateLimiter;
    private final RealtimeEventPublisher eventPublisher;
    private final OpsProperties properties;
    private final ObjectMapper objectMapper;

    private final AtomicLong duplicateCounter = new AtomicLong();
    private final AtomicLong invalidBatchItemCounter = new AtomicLong();

    public IngestionService(DeviceEventRepository eventRepository,
                            DeviceService deviceService,
                            EventProcessingDispatcher dispatcher,
                            IngestionRateLimiter rateLimiter,
                            RealtimeEventPublisher eventPublisher,
                            OpsProperties properties,
                            ObjectMapper objectMapper) {
        this.eventRepository = eventRepository;
        this.deviceService = deviceService;
        this.dispatcher = dispatcher;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public EventIngestResponse ingestSingle(EventIngestRequest request) {
        if (!rateLimiter.tryAcquire(1)) {
            throw new RateLimitExceededException("Ingestion rate limit exceeded; apply exponential backoff", 2);
        }
        return persistAndDispatch(request, UUID.randomUUID().toString());
    }

    public BatchEventIngestResponse ingestBatch(BatchEventIngestRequest batchRequest) {
        List<Map<String, Object>> rawEvents = batchRequest.events();
        int maxBatch = properties.getIngestion().getMaxBatchSize();
        if (rawEvents.size() > maxBatch) {
            throw new IllegalArgumentException("Batch size " + rawEvents.size() + " exceeds maximum allowed " + maxBatch);
        }
        if (!rateLimiter.tryAcquire(rawEvents.size())) {
            throw new RateLimitExceededException(
                    "Burst rate limit exceeded for batch of " + rawEvents.size() + " events", 2);
        }

        String correlationId = UUID.randomUUID().toString();
        List<EventIngestResponse> results = new ArrayList<>(rawEvents.size());
        int accepted = 0;
        int duplicates = 0;
        int rejected = 0;

        for (Map<String, Object> raw : rawEvents) {
            try {
                EventIngestRequest parsed = parseAndValidateRawEvent(raw);
                EventIngestResponse response = persistAndDispatch(parsed, correlationId);
                results.add(response);
                if (response.duplicate()) duplicates++;
                else accepted++;
            } catch (IllegalArgumentException ex) {
                rejected++;
                invalidBatchItemCounter.incrementAndGet();
                results.add(new EventIngestResponse(
                        extractString(raw, "eventId"), extractString(raw, "deviceId"),
                        "REJECTED", false, false, false, false, Instant.now(), ex.getMessage()));
            }
        }
        return new BatchEventIngestResponse(rawEvents.size(), accepted, duplicates, rejected, results);
    }

    @Transactional(readOnly = true)
    public List<EventResponse> listRecent(String deviceId, String eventType, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        PageRequest page = PageRequest.of(0, safeLimit);
        boolean hasDevice = deviceId != null && !deviceId.isBlank();
        boolean hasType = eventType != null && !eventType.isBlank();

        List<DeviceEvent> events;
        if (hasDevice && hasType) {
            events = eventRepository.findByDeviceIdAndEventTypeOrderByOccurredAtDesc(
                    deviceId.trim(), eventType.trim(), page);
        } else if (hasDevice) {
            events = eventRepository.findByDeviceIdOrderByOccurredAtDesc(deviceId.trim(), page);
        } else if (hasType) {
            events = eventRepository.findByEventTypeOrderByOccurredAtDesc(eventType.trim(), page);
        } else {
            events = eventRepository.findAllByOrderByOccurredAtDesc(page);
        }
        return events.stream().map(this::toResponse).toList();
    }

    public long getDuplicateRejectedCount() { return duplicateCounter.get(); }
    public long getInvalidBatchItemCount() { return invalidBatchItemCounter.get(); }

    public EventResponse toResponse(DeviceEvent event) {
        Map<String, Object> payload;
        try {
            payload = objectMapper.readValue(event.getPayloadJson(), new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            payload = Collections.emptyMap();
        }
        return new EventResponse(
                event.getId(), event.getEventId(), event.getDeviceId(), event.getEventType(),
                event.getOccurredAt(), event.getReceivedAt(), event.getSequenceNumber(),
                payload, event.isOutOfOrder(), event.isDelayed(), event.getProcessingStatus(),
                event.getRetryCount(), event.getLastError(), event.getProcessedAt());
    }

    private EventIngestResponse persistAndDispatch(EventIngestRequest request, String correlationId) {
        Instant receivedAt = Instant.now();
        String payloadJson = serializeAndValidatePayload(request.payload());

        MDC.put("correlationId", correlationId);
        MDC.put("deviceId", request.deviceId());
        MDC.put("eventId", request.eventId());

        try {
            if (eventRepository.existsByDeviceIdAndEventId(request.deviceId(), request.eventId())) {
                duplicateCounter.incrementAndGet();
                log.info("Duplicate event ignored (idempotent): device={} eventId={}",
                        request.deviceId(), request.eventId());
                return new EventIngestResponse(
                        request.eventId(), request.deviceId(), "DUPLICATE",
                        true, false, false, false, receivedAt,
                        "Event already accepted; duplicate ignored idempotently");
            }

            boolean outOfOrder = deviceService.recordEventArrival(
                    request.deviceId(), request.type(), request.timestamp(), receivedAt, request.sequenceNumber());
            long delaySeconds = Duration.between(request.timestamp(), receivedAt).getSeconds();
            boolean delayed = delaySeconds > properties.getIngestion().getOutOfOrderGraceSeconds();

            DeviceEvent entity = new DeviceEvent();
            entity.setEventId(request.eventId().trim());
            entity.setDeviceId(request.deviceId().trim());
            entity.setEventType(request.type().trim());
            entity.setOccurredAt(request.timestamp());
            entity.setReceivedAt(receivedAt);
            entity.setSequenceNumber(request.sequenceNumber());
            entity.setPayloadJson(payloadJson);
            entity.setOutOfOrder(outOfOrder);
            entity.setDelayed(delayed);
            entity.setProcessingStatus(EventProcessingStatus.PENDING);
            entity.setCorrelationId(correlationId);

            DeviceEvent saved;
            try {
                saved = eventRepository.saveAndFlush(entity);
            } catch (DataIntegrityViolationException ex) {
                duplicateCounter.incrementAndGet();
                log.info("Concurrent duplicate event caught by DB unique constraint: device={} eventId={}",
                        request.deviceId(), request.eventId());
                return new EventIngestResponse(
                        request.eventId(), request.deviceId(), "DUPLICATE",
                        true, false, false, false, receivedAt,
                        "Event already accepted concurrently; duplicate ignored idempotently");
            }

            eventPublisher.publish("event", toResponse(saved));
            boolean queued = dispatcher.dispatch(saved.getId());

            String message = queued
                    ? (outOfOrder || delayed ? "Event accepted (flagged delayed/out-of-order) and queued" : "Event accepted and queued")
                    : "Event persisted durably as PENDING; processing deferred due to backpressure";

            return new EventIngestResponse(
                    saved.getEventId(), saved.getDeviceId(), "ACCEPTED",
                    false, outOfOrder, delayed, queued, receivedAt, message);
        } finally {
            MDC.remove("correlationId");
            MDC.remove("deviceId");
            MDC.remove("eventId");
        }
    }

    private String serializeAndValidatePayload(Map<String, Object> payload) {
        if (payload == null) throw new IllegalArgumentException("payload must be a JSON object");
        try {
            String json = objectMapper.writeValueAsString(payload);
            int maxBytes = properties.getIngestion().getMaxPayloadBytes();
            if (json.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
                throw new IllegalArgumentException("payload exceeds maximum size of " + maxBytes + " bytes");
            }
            return json;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("payload could not be serialized to JSON");
        }
    }

    @SuppressWarnings("unchecked")
    private EventIngestRequest parseAndValidateRawEvent(Map<String, Object> raw) {
        if (raw == null) throw new IllegalArgumentException("Event entry must be a JSON object");
        String eventId = requireNonBlank(raw, "eventId");
        String deviceId = requireNonBlank(raw, "deviceId");
        String type = requireNonBlank(raw, "type");
        String tsRaw = requireNonBlank(raw, "timestamp");

        Instant timestamp;
        try {
            timestamp = Instant.parse(tsRaw);
        } catch (Exception ex) {
            throw new IllegalArgumentException("timestamp must be valid ISO-8601 UTC string: " + tsRaw);
        }

        Long sequenceNumber = null;
        Object seqObj = raw.get("sequenceNumber");
        if (seqObj != null) {
            if (seqObj instanceof Number num) {
                sequenceNumber = num.longValue();
            } else {
                try {
                    sequenceNumber = Long.parseLong(seqObj.toString());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("sequenceNumber must be numeric");
                }
            }
        }

        Object payloadObj = raw.get("payload");
        if (!(payloadObj instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("payload must be a JSON object");
        }
        return new EventIngestRequest(eventId, deviceId, type, timestamp, sequenceNumber, (Map<String, Object>) payloadObj);
    }

    private String requireNonBlank(Map<String, Object> raw, String field) {
        String value = extractString(raw, field);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required and must be non-blank");
        }
        return value.trim();
    }

    private String extractString(Map<String, Object> raw, String field) {
        if (raw == null || raw.get(field) == null) return null;
        return raw.get(field).toString();
    }
}
