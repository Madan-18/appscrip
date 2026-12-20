package com.appscrip.simulator;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Append-only JSONL local buffer used by simulated devices while disconnected.
 * Survives simulator restarts and drains cleanly once connectivity is restored.
 */
public class BufferedEventStore {

    private final Path filePath;
    private final ObjectMapper objectMapper;
    private final int maxBufferedEvents;

    public BufferedEventStore(Path filePath, int maxBufferedEvents) {
        this.filePath = filePath;
        this.maxBufferedEvents = maxBufferedEvents;
        this.objectMapper = new ObjectMapper();
    }

    public synchronized void append(Map<String, Object> event) throws IOException {
        Files.createDirectories(filePath.getParent());
        List<Map<String, Object>> current = readAll();
        if (current.size() >= maxBufferedEvents) {
            current.remove(0);
            current.add(event);
            rewrite(current);
            return;
        }
        String line = objectMapper.writeValueAsString(event) + System.lineSeparator();
        Files.writeString(filePath, line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    public synchronized List<Map<String, Object>> readAll() throws IOException {
        if (!Files.exists(filePath)) {
            return new ArrayList<>();
        }
        List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
        List<Map<String, Object>> events = new ArrayList<>();
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            events.add(objectMapper.readValue(line, new TypeReference<Map<String, Object>>() {}));
        }
        return events;
    }

    public synchronized int size() throws IOException {
        return readAll().size();
    }

    public synchronized void clear() throws IOException {
        if (Files.exists(filePath)) {
            Files.delete(filePath);
        }
    }

    private void rewrite(List<Map<String, Object>> events) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> event : events) {
            sb.append(objectMapper.writeValueAsString(event)).append(System.lineSeparator());
        }
        Files.writeString(filePath, sb.toString(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }
}
