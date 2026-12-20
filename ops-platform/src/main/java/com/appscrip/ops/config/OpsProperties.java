package com.appscrip.ops.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ops")
public class OpsProperties {

    private Ingestion ingestion = new Ingestion();
    private Processing processing = new Processing();
    private Heartbeat heartbeat = new Heartbeat();
    private Incidents incidents = new Incidents();
    private Notifications notifications = new Notifications();
    private Bootstrap bootstrap = new Bootstrap();

    public Ingestion getIngestion() { return ingestion; }
    public void setIngestion(Ingestion ingestion) { this.ingestion = ingestion; }
    public Processing getProcessing() { return processing; }
    public void setProcessing(Processing processing) { this.processing = processing; }
    public Heartbeat getHeartbeat() { return heartbeat; }
    public void setHeartbeat(Heartbeat heartbeat) { this.heartbeat = heartbeat; }
    public Incidents getIncidents() { return incidents; }
    public void setIncidents(Incidents incidents) { this.incidents = incidents; }
    public Notifications getNotifications() { return notifications; }
    public void setNotifications(Notifications notifications) { this.notifications = notifications; }
    public Bootstrap getBootstrap() { return bootstrap; }
    public void setBootstrap(Bootstrap bootstrap) { this.bootstrap = bootstrap; }

    public static class Ingestion {
        private int rateLimitPerSecond = 200;
        private int maxBurst = 400;
        private int maxBatchSize = 500;
        private int maxPayloadBytes = 65536;
        private int outOfOrderGraceSeconds = 10;

        public int getRateLimitPerSecond() { return rateLimitPerSecond; }
        public void setRateLimitPerSecond(int rateLimitPerSecond) { this.rateLimitPerSecond = rateLimitPerSecond; }
        public int getMaxBurst() { return maxBurst; }
        public void setMaxBurst(int maxBurst) { this.maxBurst = maxBurst; }
        public int getMaxBatchSize() { return maxBatchSize; }
        public void setMaxBatchSize(int maxBatchSize) { this.maxBatchSize = maxBatchSize; }
        public int getMaxPayloadBytes() { return maxPayloadBytes; }
        public void setMaxPayloadBytes(int maxPayloadBytes) { this.maxPayloadBytes = maxPayloadBytes; }
        public int getOutOfOrderGraceSeconds() { return outOfOrderGraceSeconds; }
        public void setOutOfOrderGraceSeconds(int outOfOrderGraceSeconds) { this.outOfOrderGraceSeconds = outOfOrderGraceSeconds; }
    }

    public static class Processing {
        private int queueCapacity = 500;
        private int coreWorkers = 4;
        private int maxWorkers = 8;
        private int maxRetries = 3;
        private int retryBaseDelaySeconds = 5;
        private long recoverySweepIntervalMs = 10000;
        private int recoveryBatchSize = 100;
        private int stuckProcessingTimeoutSeconds = 60;

        public int getQueueCapacity() { return queueCapacity; }
        public void setQueueCapacity(int queueCapacity) { this.queueCapacity = queueCapacity; }
        public int getCoreWorkers() { return coreWorkers; }
        public void setCoreWorkers(int coreWorkers) { this.coreWorkers = coreWorkers; }
        public int getMaxWorkers() { return maxWorkers; }
        public void setMaxWorkers(int maxWorkers) { this.maxWorkers = maxWorkers; }
        public int getMaxRetries() { return maxRetries; }
        public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
        public int getRetryBaseDelaySeconds() { return retryBaseDelaySeconds; }
        public void setRetryBaseDelaySeconds(int retryBaseDelaySeconds) { this.retryBaseDelaySeconds = retryBaseDelaySeconds; }
        public long getRecoverySweepIntervalMs() { return recoverySweepIntervalMs; }
        public void setRecoverySweepIntervalMs(long recoverySweepIntervalMs) { this.recoverySweepIntervalMs = recoverySweepIntervalMs; }
        public int getRecoveryBatchSize() { return recoveryBatchSize; }
        public void setRecoveryBatchSize(int recoveryBatchSize) { this.recoveryBatchSize = recoveryBatchSize; }
        public int getStuckProcessingTimeoutSeconds() { return stuckProcessingTimeoutSeconds; }
        public void setStuckProcessingTimeoutSeconds(int stuckProcessingTimeoutSeconds) { this.stuckProcessingTimeoutSeconds = stuckProcessingTimeoutSeconds; }
    }

    public static class Heartbeat {
        private long checkIntervalMs = 10000;
        private int defaultTimeoutSeconds = 45;

        public long getCheckIntervalMs() { return checkIntervalMs; }
        public void setCheckIntervalMs(long checkIntervalMs) { this.checkIntervalMs = checkIntervalMs; }
        public int getDefaultTimeoutSeconds() { return defaultTimeoutSeconds; }
        public void setDefaultTimeoutSeconds(int defaultTimeoutSeconds) { this.defaultTimeoutSeconds = defaultTimeoutSeconds; }
    }

    public static class Incidents {
        private int defaultCooldownSeconds = 60;

        public int getDefaultCooldownSeconds() { return defaultCooldownSeconds; }
        public void setDefaultCooldownSeconds(int defaultCooldownSeconds) { this.defaultCooldownSeconds = defaultCooldownSeconds; }
    }

    public static class Notifications {
        private boolean enabled = true;
        private long dispatchIntervalMs = 5000;
        private int maxRetries = 4;
        private int retryBaseDelaySeconds = 5;
        private String webhookUrl = "";
        private boolean simulateOutage = false;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getDispatchIntervalMs() { return dispatchIntervalMs; }
        public void setDispatchIntervalMs(long dispatchIntervalMs) { this.dispatchIntervalMs = dispatchIntervalMs; }
        public int getMaxRetries() { return maxRetries; }
        public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
        public int getRetryBaseDelaySeconds() { return retryBaseDelaySeconds; }
        public void setRetryBaseDelaySeconds(int retryBaseDelaySeconds) { this.retryBaseDelaySeconds = retryBaseDelaySeconds; }
        public String getWebhookUrl() { return webhookUrl; }
        public void setWebhookUrl(String webhookUrl) { this.webhookUrl = webhookUrl; }
        public boolean isSimulateOutage() { return simulateOutage; }
        public void setSimulateOutage(boolean simulateOutage) { this.simulateOutage = simulateOutage; }
    }

    public static class Bootstrap {
        private boolean seedSampleData = true;

        public boolean isSeedSampleData() { return seedSampleData; }
        public void setSeedSampleData(boolean seedSampleData) { this.seedSampleData = seedSampleData; }
    }
}
