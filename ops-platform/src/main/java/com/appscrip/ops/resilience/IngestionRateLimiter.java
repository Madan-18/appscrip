package com.appscrip.ops.resilience;

import com.appscrip.ops.config.OpsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe token bucket limiter protecting ingestion endpoints against sudden extreme bursts.
 */
@Component
public class IngestionRateLimiter {

    private final double refillTokensPerNano;
    private final double maxTokens;
    private double availableTokens;
    private long lastRefillNanos;
    private final AtomicLong rejectedCount = new AtomicLong();

    @Autowired
    public IngestionRateLimiter(OpsProperties properties) {
        this(properties.getIngestion().getRateLimitPerSecond(), properties.getIngestion().getMaxBurst());
    }

    public IngestionRateLimiter(int tokensPerSecond, int maxBurst) {
        if (tokensPerSecond <= 0 || maxBurst <= 0) {
            throw new IllegalArgumentException("Rate limit and burst must be positive");
        }
        this.refillTokensPerNano = tokensPerSecond / 1_000_000_000.0;
        this.maxTokens = maxBurst;
        this.availableTokens = maxBurst;
        this.lastRefillNanos = System.nanoTime();
    }

    public synchronized boolean tryAcquire(int permits) {
        refill(System.nanoTime());
        if (availableTokens >= permits) {
            availableTokens -= permits;
            return true;
        }
        rejectedCount.incrementAndGet();
        return false;
    }

    public boolean tryAcquire() {
        return tryAcquire(1);
    }

    public long getRejectedCount() {
        return rejectedCount.get();
    }

    public synchronized double getAvailableTokens() {
        refill(System.nanoTime());
        return availableTokens;
    }

    private void refill(long nowNanos) {
        long elapsed = nowNanos - lastRefillNanos;
        if (elapsed > 0) {
            availableTokens = Math.min(maxTokens, availableTokens + elapsed * refillTokensPerNano);
            lastRefillNanos = nowNanos;
        }
    }
}

