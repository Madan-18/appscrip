package com.appscrip.ops.controller;

import com.appscrip.ops.dto.response.EventIngestResponse;
import com.appscrip.ops.exception.GlobalExceptionHandler;
import com.appscrip.ops.exception.RateLimitExceededException;
import com.appscrip.ops.service.IngestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@Import(GlobalExceptionHandler.class)
class EventControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private IngestionService ingestionService;

    @Test
    void returns202AcceptedForValidNewEvent() throws Exception {
        when(ingestionService.ingestSingle(any())).thenReturn(new EventIngestResponse(
                "evt-1", "dev-1", "ACCEPTED", false, false, false, true, Instant.now(), "Event accepted"));

        String json = """
                {
                  "eventId": "evt-1",
                  "deviceId": "dev-1",
                  "type": "TEMPERATURE_READING",
                  "timestamp": "2026-12-19T12:00:00Z",
                  "payload": { "temperature": 84.2 }
                }
                """;

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.duplicate").value(false));
    }

    @Test
    void returns200OkForDuplicateEvent() throws Exception {
        when(ingestionService.ingestSingle(any())).thenReturn(new EventIngestResponse(
                "evt-dup", "dev-1", "DUPLICATE", true, false, false, false, Instant.now(), "Duplicate ignored"));

        String json = """
                {
                  "eventId": "evt-dup",
                  "deviceId": "dev-1",
                  "type": "HEARTBEAT",
                  "timestamp": "2026-12-19T12:00:00Z",
                  "payload": {}
                }
                """;

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"))
                .andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void returns400BadRequestForMissingRequiredFields() throws Exception {
        String badJson = """
                {
                  "deviceId": "dev-1",
                  "payload": { "temperature": 22.0 }
                }
                """;

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation failed"));
    }

    @Test
    void returns400BadRequestForMalformedJson() throws Exception {
        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ this is not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed payload"));
    }

    @Test
    void returns429WithRetryAfterHeaderWhenRateLimited() throws Exception {
        when(ingestionService.ingestSingle(any()))
                .thenThrow(new RateLimitExceededException("Burst limit exceeded", 2));

        String json = """
                {
                  "eventId": "evt-burst",
                  "deviceId": "dev-1",
                  "type": "HEARTBEAT",
                  "timestamp": "2026-12-19T12:00:00Z",
                  "payload": {}
                }
                """;

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "2"));
    }
}

