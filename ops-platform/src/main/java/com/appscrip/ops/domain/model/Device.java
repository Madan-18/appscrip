package com.appscrip.ops.domain.model;

import com.appscrip.ops.domain.enums.DeviceStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "devices", indexes = {
        @Index(name = "idx_devices_status", columnList = "status"),
        @Index(name = "idx_devices_last_seen_at", columnList = "last_seen_at")
})
public class Device {

    @Id
    @Column(name = "device_id", length = 128, nullable = false)
    private String deviceId;

    @Column(name = "name", length = 200, nullable = false)
    private String name;

    @Column(name = "location", length = 200, nullable = false)
    private String location;

    @Column(name = "device_type", length = 100, nullable = false)
    private String deviceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private DeviceStatus status = DeviceStatus.UNKNOWN;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "last_sequence_number")
    private Long lastSequenceNumber;

    @Column(name = "last_event_type", length = 100)
    private String lastEventType;

    @Column(name = "total_events", nullable = false)
    private long totalEvents = 0L;

    @Column(name = "heartbeat_timeout_seconds", nullable = false)
    private int heartbeatTimeoutSeconds = 45;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    public Device() {}

    public Device(String deviceId, String name, String location, String deviceType, int heartbeatTimeoutSeconds) {
        this.deviceId = deviceId;
        this.name = name;
        this.location = location;
        this.deviceType = deviceType;
        this.status = DeviceStatus.UNKNOWN;
        this.registeredAt = Instant.now();
        this.heartbeatTimeoutSeconds = heartbeatTimeoutSeconds;
    }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getDeviceType() { return deviceType; }
    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }
    public DeviceStatus getStatus() { return status; }
    public void setStatus(DeviceStatus status) { this.status = status; }
    public Instant getRegisteredAt() { return registeredAt; }
    public void setRegisteredAt(Instant registeredAt) { this.registeredAt = registeredAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public Instant getLastEventAt() { return lastEventAt; }
    public void setLastEventAt(Instant lastEventAt) { this.lastEventAt = lastEventAt; }
    public Long getLastSequenceNumber() { return lastSequenceNumber; }
    public void setLastSequenceNumber(Long lastSequenceNumber) { this.lastSequenceNumber = lastSequenceNumber; }
    public String getLastEventType() { return lastEventType; }
    public void setLastEventType(String lastEventType) { this.lastEventType = lastEventType; }
    public long getTotalEvents() { return totalEvents; }
    public void setTotalEvents(long totalEvents) { this.totalEvents = totalEvents; }
    public int getHeartbeatTimeoutSeconds() { return heartbeatTimeoutSeconds; }
    public void setHeartbeatTimeoutSeconds(int heartbeatTimeoutSeconds) { this.heartbeatTimeoutSeconds = heartbeatTimeoutSeconds; }
    public String getMetadataJson() { return metadataJson; }
    public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
}
