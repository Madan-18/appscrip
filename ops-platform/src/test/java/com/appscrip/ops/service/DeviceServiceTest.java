package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.model.Device;
import com.appscrip.ops.repository.DeviceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceServiceTest {

    @Mock
    private DeviceRepository deviceRepository;
    @Mock
    private ActivityLogService activityLogService;
    @Mock
    private RealtimeEventPublisher eventPublisher;

    private DeviceService deviceService;

    @BeforeEach
    void setUp() {
        deviceService = new DeviceService(
                deviceRepository, activityLogService, eventPublisher,
                new OpsProperties(), new ObjectMapper());
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void outOfOrderEventDoesNotRegressLastEventTimestampOrSequence() {
        Instant newerTime = Instant.parse("2026-12-19T12:05:00Z");
        Instant olderTime = Instant.parse("2026-12-19T12:00:00Z");
        Instant receivedAt = Instant.parse("2026-12-19T12:05:10Z");

        Device existing = new Device("dev-1", "Sensor 1", "Zone A", "THERMAL", 45);
        existing.setStatus(DeviceStatus.ONLINE);
        existing.setLastEventAt(newerTime);
        existing.setLastSequenceNumber(10L);
        existing.setLastEventType("TEMPERATURE_READING");

        when(deviceRepository.findById("dev-1")).thenReturn(Optional.of(existing));

        boolean outOfOrder = deviceService.recordEventArrival("dev-1", "HEARTBEAT", olderTime, receivedAt, 5L);

        assertTrue(outOfOrder);
        ArgumentCaptor<Device> captor = ArgumentCaptor.forClass(Device.class);
        verify(deviceRepository).save(captor.capture());
        Device saved = captor.getValue();
        assertEquals(newerTime, saved.getLastEventAt());
        assertEquals(10L, saved.getLastSequenceNumber());
        assertEquals("TEMPERATURE_READING", saved.getLastEventType());
        assertEquals(1L, saved.getTotalEvents());
    }

    @Test
    void offlineDeviceTransitionsBackToOnlineAndLogsReconnect() {
        Device offline = new Device("dev-2", "Sensor 2", "Zone B", "THERMAL", 45);
        offline.setStatus(DeviceStatus.OFFLINE);

        when(deviceRepository.findById("dev-2")).thenReturn(Optional.of(offline));

        Instant now = Instant.now();
        boolean outOfOrder = deviceService.recordEventArrival("dev-2", "HEARTBEAT", now, now, 1L);

        assertFalse(outOfOrder);
        assertEquals(DeviceStatus.ONLINE, offline.getStatus());
        verify(activityLogService).record(eq("DEVICE"), eq("INFO"), eq("dev-2"), eq(null), contains("reconnected"));
    }
}

