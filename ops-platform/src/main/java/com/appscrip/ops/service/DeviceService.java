package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.model.Device;
import com.appscrip.ops.dto.request.DeviceRegisterRequest;
import com.appscrip.ops.dto.response.DeviceResponse;
import com.appscrip.ops.exception.ResourceNotFoundException;
import com.appscrip.ops.repository.DeviceRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final ActivityLogService activityLogService;
    private final RealtimeEventPublisher eventPublisher;
    private final OpsProperties properties;
    private final ObjectMapper objectMapper;

    public DeviceService(DeviceRepository deviceRepository,
                         ActivityLogService activityLogService,
                         RealtimeEventPublisher eventPublisher,
                         OpsProperties properties,
                         ObjectMapper objectMapper) {
        this.deviceRepository = deviceRepository;
        this.activityLogService = activityLogService;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DeviceResponse registerOrUpdate(DeviceRegisterRequest request) {
        Device device = deviceRepository.findById(request.deviceId()).orElseGet(() -> {
            Device created = new Device(
                    request.deviceId(),
                    request.name(),
                    request.location(),
                    request.deviceType() != null && !request.deviceType().isBlank() ? request.deviceType() : "SENSOR",
                    request.heartbeatTimeoutSeconds() != null
                            ? request.heartbeatTimeoutSeconds()
                            : properties.getHeartbeat().getDefaultTimeoutSeconds()
            );
            return created;
        });

        boolean isNew = device.getTotalEvents() == 0 && !deviceRepository.existsById(request.deviceId());
        device.setName(request.name());
        device.setLocation(request.location());
        if (request.deviceType() != null && !request.deviceType().isBlank()) {
            device.setDeviceType(request.deviceType());
        }
        if (request.heartbeatTimeoutSeconds() != null) {
            device.setHeartbeatTimeoutSeconds(request.heartbeatTimeoutSeconds());
        }
        if (request.metadata() != null) {
            device.setMetadataJson(serializeMetadata(request.metadata()));
        }

        Device saved = deviceRepository.save(device);
        if (isNew) {
            activityLogService.record("DEVICE", "INFO", saved.getDeviceId(), null,
                    "Registered device '" + saved.getName() + "' at " + saved.getLocation());
        }
        DeviceResponse response = toResponse(saved);
        eventPublisher.publish("device", response);
        return response;
    }

    /**
     * Updates device liveness and telemetry pointers while protecting against out-of-order events.
     * Older historical events never regress lastEventAt or lastSequenceNumber.
     *
     * @return true if the incoming event arrived out of order relative to the device's latest known event.
     */
    @Transactional
    public boolean recordEventArrival(String deviceId, String eventType, Instant occurredAt,
                                      Instant receivedAt, Long sequenceNumber) {
        Device device = deviceRepository.findById(deviceId).orElseGet(() -> {
            Device auto = new Device(
                    deviceId,
                    deviceId,
                    "Unknown Location",
                    "AUTO_DISCOVERED",
                    properties.getHeartbeat().getDefaultTimeoutSeconds()
            );
            activityLogService.record("DEVICE", "INFO", deviceId, null,
                    "Auto-registered device '" + deviceId + "' on first event");
            return auto;
        });

        DeviceStatus previousStatus = device.getStatus();
        boolean outOfOrder = false;

        if (device.getLastEventAt() != null && occurredAt.isBefore(device.getLastEventAt())) {
            outOfOrder = true;
        }
        if (sequenceNumber != null && device.getLastSequenceNumber() != null
                && sequenceNumber < device.getLastSequenceNumber()) {
            outOfOrder = true;
        }

        if (device.getLastEventAt() == null || !occurredAt.isBefore(device.getLastEventAt())) {
            device.setLastEventAt(occurredAt);
            device.setLastEventType(eventType);
        }
        if (sequenceNumber != null && (device.getLastSequenceNumber() == null
                || sequenceNumber > device.getLastSequenceNumber())) {
            device.setLastSequenceNumber(sequenceNumber);
        }

        device.setLastSeenAt(receivedAt);
        device.setTotalEvents(device.getTotalEvents() + 1);
        device.setStatus(DeviceStatus.ONLINE);

        Device saved = deviceRepository.save(device);
        if (previousStatus == DeviceStatus.OFFLINE) {
            activityLogService.record("DEVICE", "INFO", saved.getDeviceId(), null,
                    "Device reconnected and resumed reporting (status: ONLINE)");
        }
        eventPublisher.publish("device", toResponse(saved));
        return outOfOrder;
    }

    @Transactional
    public DeviceResponse markOffline(Device device, String reason) {
        device.setStatus(DeviceStatus.OFFLINE);
        Device saved = deviceRepository.save(device);
        activityLogService.record("DEVICE", "WARN", saved.getDeviceId(), null, reason);
        DeviceResponse response = toResponse(saved);
        eventPublisher.publish("device", response);
        return response;
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> listAll() {
        return deviceRepository.findAllByOrderByDeviceIdAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public DeviceResponse getById(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));
        return toResponse(device);
    }

    public DeviceResponse toResponse(Device device) {
        return new DeviceResponse(
                device.getDeviceId(),
                device.getName(),
                device.getLocation(),
                device.getDeviceType(),
                device.getStatus(),
                device.getRegisteredAt(),
                device.getLastSeenAt(),
                device.getLastEventAt(),
                device.getLastSequenceNumber(),
                device.getLastEventType(),
                device.getTotalEvents(),
                device.getHeartbeatTimeoutSeconds(),
                deserializeMetadata(device.getMetadataJson())
        );
    }

    private String serializeMetadata(Map<String, Object> metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Map<String, Object> deserializeMetadata(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }
}

