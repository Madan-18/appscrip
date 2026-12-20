package com.appscrip.ops.controller;

import com.appscrip.ops.health.OpsPlatformHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/health")
public class HealthCheckController {

    private final OpsPlatformHealthIndicator healthIndicator;

    public HealthCheckController(OpsPlatformHealthIndicator healthIndicator) {
        this.healthIndicator = healthIndicator;
    }

    @GetMapping
    public Map<String, Object> health() {
        Health h = healthIndicator.health();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", h.getStatus().getCode());
        result.put("timestamp", Instant.now().toString());
        result.put("details", h.getDetails());
        return result;
    }
}
