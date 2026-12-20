package com.appscrip.ops.scheduler;

import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.enums.EvaluationOutcome;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.Device;
import com.appscrip.ops.domain.model.Incident;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.repository.DeviceRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.appscrip.ops.service.DeviceService;
import com.appscrip.ops.service.IncidentService;
import com.appscrip.ops.service.RuleEngineService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HeartbeatMonitorSchedulerTest {

    @Mock
    private DeviceRepository deviceRepository;
    @Mock
    private RuleRepository ruleRepository;
    @Mock
    private DeviceService deviceService;
    @Mock
    private IncidentService incidentService;
    @Mock
    private RuleEngineService ruleEngineService;

    @Test
    void marksSilentDeviceOfflineAndTriggersHeartbeatTimeoutIncident() {
        Device silentDevice = new Device("dev-silent", "Remote Unit", "Site X", "SENSOR", 30);
        silentDevice.setStatus(DeviceStatus.ONLINE);
        silentDevice.setLastSeenAt(Instant.now().minusSeconds(90));

        Rule timeoutRule = new Rule();
        timeoutRule.setId(5L);
        timeoutRule.setName("Device Silent");
        timeoutRule.setRuleType(RuleType.HEARTBEAT_TIMEOUT);
        timeoutRule.setSeverity(IncidentSeverity.WARNING);
        timeoutRule.setTimeoutSeconds(45);
        timeoutRule.setEnabled(true);

        Incident inc = new Incident();
        inc.setId(101L);

        when(deviceRepository.findAll()).thenReturn(List.of(silentDevice));
        when(ruleRepository.findByEnabledTrueAndRuleType(RuleType.HEARTBEAT_TIMEOUT))
                .thenReturn(List.of(timeoutRule));
        when(incidentService.triggerIncident(eq(timeoutRule), eq("dev-silent"), eq(null), any(), any(), any()))
                .thenReturn(new IncidentService.IncidentTriggerResult(
                        EvaluationOutcome.CREATED_INCIDENT, inc, "Created incident #101"));

        HeartbeatMonitorScheduler scheduler = new HeartbeatMonitorScheduler(
                deviceRepository, ruleRepository, deviceService, incidentService, ruleEngineService);

        scheduler.checkHeartbeats();

        verify(deviceService).markOffline(eq(silentDevice), contains("marked OFFLINE"));
        verify(incidentService).triggerIncident(eq(timeoutRule), eq("dev-silent"), eq(null), any(), any(), any());
        verify(ruleEngineService).recordEvaluation(eq(timeoutRule), eq("dev-silent"), eq(null),
                eq(101L), eq(EvaluationOutcome.CREATED_INCIDENT), any());
    }
}

