package com.appscrip.ops.controller;

import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.dto.request.IncidentActionRequest;
import com.appscrip.ops.dto.response.IncidentDetailResponse;
import com.appscrip.ops.dto.response.IncidentResponse;
import com.appscrip.ops.service.IncidentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @GetMapping
    public List<IncidentResponse> list(
            @RequestParam(required = false) IncidentState state,
            @RequestParam(required = false) String deviceId,
            @RequestParam(defaultValue = "50") int limit) {
        return incidentService.list(state, deviceId, limit);
    }

    @GetMapping("/{id}")
    public IncidentDetailResponse getDetail(@PathVariable Long id) {
        return incidentService.getDetail(id);
    }

    @PostMapping("/{id}/acknowledge")
    public IncidentResponse acknowledge(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) IncidentActionRequest request) {
        return incidentService.acknowledge(id, request);
    }

    @PostMapping("/{id}/resolve")
    public IncidentResponse resolve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) IncidentActionRequest request) {
        return incidentService.resolve(id, request);
    }
}
