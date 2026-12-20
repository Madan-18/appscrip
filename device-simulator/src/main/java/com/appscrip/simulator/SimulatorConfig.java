package com.appscrip.simulator;

import java.nio.file.Path;

public record SimulatorConfig(
        String platformBaseUrl,
        int deviceCount,
        long intervalMs,
        Path bufferDir,
        int outageEveryTicks,
        int outageTicks,
        int spikeEveryTicks,
        int maxTicks
) {
    public static SimulatorConfig fromEnv() {
        return new SimulatorConfig(
                env("PLATFORM_BASE_URL", "http://localhost:8080"),
                intEnv("SIM_DEVICE_COUNT", 4),
                longEnv("SIM_INTERVAL_MS", 3000L),
                Path.of(env("SIM_BUFFER_DIR", "./data/sim-buffers")),
                intEnv("SIM_OUTAGE_EVERY_TICKS", 10),
                intEnv("SIM_OUTAGE_TICKS", 4),
                intEnv("SIM_SPIKE_EVERY_TICKS", 7),
                intEnv("SIM_MAX_TICKS", 0)
        );
    }

    private static String env(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    private static int intEnv(String key, int fallback) {
        try {
            return Integer.parseInt(env(key, String.valueOf(fallback)));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static long longEnv(String key, long fallback) {
        try {
            return Long.parseLong(env(key, String.valueOf(fallback)));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
