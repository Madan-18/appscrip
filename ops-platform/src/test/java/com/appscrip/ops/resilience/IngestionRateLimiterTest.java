package com.appscrip.ops.resilience;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngestionRateLimiterTest {

    @Test
    void allowsBurstUpToCapacityAndRejectsExcess() {
        IngestionRateLimiter limiter = new IngestionRateLimiter(10, 3);

        assertTrue(limiter.tryAcquire(1));
        assertTrue(limiter.tryAcquire(1));
        assertTrue(limiter.tryAcquire(1));
        assertFalse(limiter.tryAcquire(1));
        assertEquals(1L, limiter.getRejectedCount());
    }

    @Test
    void refillsTokensOverTime() throws InterruptedException {
        IngestionRateLimiter limiter = new IngestionRateLimiter(20, 2);

        assertTrue(limiter.tryAcquire(2));
        assertFalse(limiter.tryAcquire(1));

        Thread.sleep(120);
        assertTrue(limiter.tryAcquire(1));
    }

    @Test
    void rejectsBatchLargerThanAvailableTokensWithoutPartialDeduction() {
        IngestionRateLimiter limiter = new IngestionRateLimiter(1, 5);

        assertFalse(limiter.tryAcquire(10));
        assertTrue(limiter.tryAcquire(5));
    }
}

