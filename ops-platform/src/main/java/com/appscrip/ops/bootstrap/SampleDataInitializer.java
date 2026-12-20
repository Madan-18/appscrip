package com.appscrip.ops.bootstrap;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.ComparisonOperator;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.dto.request.DeviceRegisterRequest;
import com.appscrip.ops.dto.request.RuleCreateRequest;
import com.appscrip.ops.repository.DeviceRepository;
import com.appscrip.ops.repository.RuleRepository;
import com.appscrip.ops.service.DeviceService;
import com.appscrip.ops.service.RuleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SampleDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SampleDataInitializer.class);

    private final OpsProperties properties;
    private final DeviceRepository deviceRepository;
    private final RuleRepository ruleRepository;
    private final DeviceService deviceService;
    private final RuleService ruleService;

    public SampleDataInitializer(OpsProperties properties,
                                 DeviceRepository deviceRepository,
                                 RuleRepository ruleRepository,
                                 DeviceService deviceService,
                                 RuleService ruleService) {
        this.properties = properties;
        this.deviceRepository = deviceRepository;
        this.ruleRepository = ruleRepository;
        this.deviceService = deviceService;
        this.ruleService = ruleService;
    }

    @Override
    public void run(String... args) {
        if (!properties.getBootstrap().isSeedSampleData()) {
            return;
        }

        if (ruleRepository.count() == 0) {
            log.info("Seeding default operational rules...");
            ruleService.create(new RuleCreateRequest(
                    "High Temperature Alert",
                    "Trigger incident when device temperature exceeds 80°C",
                    RuleType.THRESHOLD, IncidentSeverity.CRITICAL,
                    "TEMPERATURE_READING", null, "temperature",
                    ComparisonOperator.GT, 80.0, null, 60, "thermal-oncall", true));
            ruleService.create(new RuleCreateRequest(
                    "Device Heartbeat Timeout",
                    "Trigger incident when a device has not reported for 45 seconds",
                    RuleType.HEARTBEAT_TIMEOUT, IncidentSeverity.WARNING,
                    null, null, null, null, null, 45, 60, "fleet-ops", true));
            ruleService.create(new RuleCreateRequest(
                    "Critical Error Event",
                    "Trigger incident immediately when a device reports CRITICAL_ERROR",
                    RuleType.EVENT_TYPE, IncidentSeverity.CRITICAL,
                    "CRITICAL_ERROR", null, null, null, null, null, 30, "incident-bridge", true));
        }

        if (deviceRepository.count() == 0) {
            log.info("Seeding sample fleet devices...");
            deviceService.registerOrUpdate(new DeviceRegisterRequest(
                    "dev-blr-01", "Cold Storage Sensor A", "Bengaluru Warehouse 1",
                    "THERMAL_SENSOR", 45, Map.of("zone", "A", "firmware", "2.4.1")));
            deviceService.registerOrUpdate(new DeviceRegisterRequest(
                    "dev-mum-02", "Chiller Unit B", "Mumbai Hub 2",
                    "HVAC_CONTROLLER", 45, Map.of("zone", "B", "firmware", "3.1.0")));
            deviceService.registerOrUpdate(new DeviceRegisterRequest(
                    "dev-del-03", "Power Gateway C", "Delhi DC East",
                    "POWER_METER", 45, Map.of("zone", "C", "firmware", "1.9.4")));
            deviceService.registerOrUpdate(new DeviceRegisterRequest(
                    "dev-hyd-04", "Rack Sensor D", "Hyderabad Lab 1",
                    "THERMAL_SENSOR", 45, Map.of("zone", "D", "firmware", "2.4.1")));
        }
    }
}
