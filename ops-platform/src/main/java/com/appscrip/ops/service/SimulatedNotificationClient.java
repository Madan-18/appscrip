package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.model.NotificationOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sends incident notifications to an optional HTTP webhook URL, or logs locally when none is configured.
 * Includes a runtime toggle to simulate external notification provider outages during demos/testing.
 */
@Component
public class SimulatedNotificationClient implements NotificationClient {

    private static final Logger log = LoggerFactory.getLogger(SimulatedNotificationClient.class);

    private final OpsProperties properties;
    private final HttpClient httpClient;
    private final AtomicBoolean outageSimulated;

    public SimulatedNotificationClient(OpsProperties properties) {
        this.properties = properties;
        this.outageSimulated = new AtomicBoolean(properties.getNotifications().isSimulateOutage());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public void send(NotificationOutbox notification) throws Exception {
        if (outageSimulated.get()) {
            throw new IllegalStateException("Simulated external notification service outage (503 Service Unavailable)");
        }

        String webhookUrl = properties.getNotifications().getWebhookUrl();
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(webhookUrl.trim()))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(notification.getPayloadJson()))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Webhook returned HTTP " + response.statusCode());
            }
            log.info("Delivered notification id={} via webhook channel={}",
                    notification.getId(), notification.getChannel());
            return;
        }

        log.info("[NOTIFICATION SENT] outboxId={} incidentId={} channel={} payload={}",
                notification.getId(), notification.getIncidentId(),
                notification.getChannel(), notification.getPayloadJson());
    }

    @Override
    public boolean isOutageSimulated() {
        return outageSimulated.get();
    }

    @Override
    public void setOutageSimulated(boolean simulated) {
        outageSimulated.set(simulated);
        log.warn("Notification outage simulation set to {}", simulated);
    }
}

