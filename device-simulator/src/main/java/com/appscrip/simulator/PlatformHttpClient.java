package com.appscrip.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public class PlatformHttpClient {

    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public PlatformHttpClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        this.objectMapper = new ObjectMapper();
    }

    public HttpResponse<String> registerDevice(Map<String, Object> device) throws Exception {
        return postJson("/api/v1/devices", device);
    }

    public HttpResponse<String> sendSingleEvent(Map<String, Object> event) throws Exception {
        return postJson("/api/v1/events", event);
    }

    public HttpResponse<String> sendBatchEvents(List<Map<String, Object>> events) throws Exception {
        return postJson("/api/v1/events/batch", Map.of("events", events));
    }

    private HttpResponse<String> postJson(String path, Object body) throws Exception {
        String json = objectMapper.writeValueAsString(body);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}

