package com.appscrip.simulator;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simulates a single field device producing telemetry, experiencing temporary disconnects,
 * buffering events locally while offline, and replaying bursts (including out-of-order & duplicates)
 * when reconnected.
 */
public class SimulatedDevice {

    private final String deviceId;
    private final String name;
    private final String location;
    private final BufferedEventStore bufferStore;
    private final PlatformHttpClient client;
    private final SimulatorConfig config;
    private final Random random = new Random();
    private final AtomicLong sequence = new AtomicLong(0);

    private boolean simulatedOffline = false;
    private int offlineRemainingTicks = 0;
    private Map<String, Object> lastSentEvent;

    public SimulatedDevice(String deviceId, String name, String location,
                           Path bufferDir, PlatformHttpClient client, SimulatorConfig config) {
        this.deviceId = deviceId;
        this.name = name;
        this.location = location;
        this.bufferStore = new BufferedEventStore(bufferDir.resolve(deviceId + ".jsonl"), 200);
        this.client = client;
        this.config = config;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void registerSafely() {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("deviceId", deviceId);
            body.put("name", name);
            body.put("location", location);
            body.put("deviceType", "THERMAL_SENSOR");
            body.put("heartbeatTimeoutSeconds", 45);
            body.put("metadata", Map.of("simulated", true));
            client.registerDevice(body);
        } catch (Exception ex) {
            System.err.println("[" + deviceId + "] Registration failed (will auto-register on event): " + ex.getMessage());
        }
    }

    public void tick(int tickNumber, boolean allowSimulatedOutage) throws IOException {
        if (allowSimulatedOutage && !simulatedOffline && config.outageEveryTicks() > 0
                && tickNumber > 0 && tickNumber % config.outageEveryTicks() == 0) {
            simulatedOffline = true;
            offlineRemainingTicks = config.outageTicks();
            System.out.println("[" + deviceId + "] >>> Entering simulated OFFLINE window (" + offlineRemainingTicks + " ticks)");
        }

        Map<String, Object> event = generateEvent(tickNumber);

        if (simulatedOffline) {
            bufferStore.append(event);
            offlineRemainingTicks--;
            System.out.println("[" + deviceId + "] OFFLINE — buffered event " + event.get("eventId")
                    + " (bufferSize=" + bufferStore.size() + ")");
            if (offlineRemainingTicks <= 0) {
                simulatedOffline = false;
                System.out.println("[" + deviceId + "] <<< Reconnecting and replaying buffered burst...");
                replayBuffer();
            }
            return;
        }

        if (bufferStore.size() > 0) {
            replayBuffer();
        }

        try {
            HttpResponse<String> response = client.sendSingleEvent(event);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                System.out.println("[" + deviceId + "] Sent " + event.get("type") + " id=" + event.get("eventId")
                        + " HTTP=" + response.statusCode());
                lastSentEvent = event;
                if (tickNumber > 0 && tickNumber % 9 == 0) {
                    HttpResponse<String> dupResp = client.sendSingleEvent(event);
                    System.out.println("[" + deviceId + "] Resent DUPLICATE id=" + event.get("eventId")
                            + " HTTP=" + dupResp.statusCode());
                }
            } else if (response.statusCode() == 429) {
                System.out.println("[" + deviceId + "] Rate-limited (429); buffering event " + event.get("eventId"));
                bufferStore.append(event);
            } else {
                System.err.println("[" + deviceId + "] Unexpected HTTP " + response.statusCode() + ": " + response.body());
            }
        } catch (Exception ex) {
            System.err.println("[" + deviceId + "] Network error; buffering event locally: " + ex.getMessage());
            bufferStore.append(event);
        }
    }

    private void replayBuffer() throws IOException {
        List<Map<String, Object>> buffered = bufferStore.readAll();
        if (buffered.isEmpty()) {
            return;
        }
        List<Map<String, Object>> batch = new ArrayList<>(buffered);
        Collections.reverse(batch);
        if (lastSentEvent != null) {
            batch.add(lastSentEvent);
        }
        try {
            HttpResponse<String> resp = client.sendBatchEvents(batch);
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                System.out.println("[" + deviceId + "] Replayed burst of " + batch.size()
                        + " events (reversed + duplicate). HTTP=" + resp.statusCode() + " body=" + resp.body());
                bufferStore.clear();
            } else {
                System.err.println("[" + deviceId + "] Replay rejected HTTP=" + resp.statusCode() + "; keeping buffer");
            }
        } catch (Exception ex) {
            System.err.println("[" + deviceId + "] Replay failed; retaining offline buffer: " + ex.getMessage());
        }
    }

    private Map<String, Object> generateEvent(int tickNumber) {
        long seq = sequence.incrementAndGet();
        boolean spike = config.spikeEveryTicks() > 0 && tickNumber > 0 && tickNumber % config.spikeEveryTicks() == 0;
        boolean criticalError = tickNumber > 0 && tickNumber % 17 == 0;

        String type;
        Map<String, Object> payload = new LinkedHashMap<>();
        if (criticalError) {
            type = "CRITICAL_ERROR";
            payload.put("code", "E_SENSOR_DRIFT");
            payload.put("message", "Sensor calibration drift detected");
        } else if (spike) {
            type = "TEMPERATURE_READING";
            double temp = 84.0 + Math.round(random.nextDouble() * 140.0) / 10.0;
            payload.put("temperature", temp);
            payload.put("humidity", 55.0 + random.nextInt(15));
            payload.put("unit", "C");
        } else {
            type = "TEMPERATURE_READING";
            double temp = 22.0 + Math.round(random.nextDouble() * 180.0) / 10.0;
            payload.put("temperature", temp);
            payload.put("humidity", 40.0 + random.nextInt(20));
            payload.put("unit", "C");
        }

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", deviceId + "-" + seq + "-" + UUID.randomUUID().toString().substring(0, 6));
        event.put("deviceId", deviceId);
        event.put("type", type);
        event.put("timestamp", Instant.now().toString());
        event.put("sequenceNumber", seq);
        event.put("payload", payload);
        return event;
    }
}
