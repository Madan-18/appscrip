package com.appscrip.ops.controller;

import com.appscrip.ops.service.RealtimeEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/stream")
public class StreamController {

    private final RealtimeEventPublisher eventPublisher;

    public StreamController(RealtimeEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return eventPublisher.subscribe();
    }
}
