package com.appscrip.ops.controller;

import com.appscrip.ops.dto.request.BatchEventIngestRequest;
import com.appscrip.ops.dto.request.EventIngestRequest;
import com.appscrip.ops.dto.response.BatchEventIngestResponse;
import com.appscrip.ops.dto.response.EventIngestResponse;
import com.appscrip.ops.dto.response.EventResponse;
import com.appscrip.ops.service.IngestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/events")
public class EventController {

    private final IngestionService ingestionService;

    public EventController(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping
    public ResponseEntity<EventIngestResponse> ingestSingle(@Valid @RequestBody EventIngestRequest request) {
        EventIngestResponse response = ingestionService.ingestSingle(request);
        HttpStatus status = response.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/batch")
    public ResponseEntity<BatchEventIngestResponse> ingestBatch(@Valid @RequestBody BatchEventIngestRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ingestionService.ingestBatch(request));
    }

    @GetMapping
    public List<EventResponse> listRecent(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "50") int limit) {
        return ingestionService.listRecent(deviceId, type, limit);
    }
}
