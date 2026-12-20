package com.appscrip.simulator;

import java.util.ArrayList;
import java.util.List;

public class DeviceSimulatorApplication {

    private static final String[] SAMPLE_IDS = {"dev-blr-01", "dev-mum-02", "dev-del-03", "dev-hyd-04"};
    private static final String[] SAMPLE_NAMES = {
            "Cold Storage Sensor A", "Chiller Unit B", "Power Gateway C", "Rack Sensor D"
    };
    private static final String[] SAMPLE_LOCATIONS = {
            "Bengaluru Warehouse 1", "Mumbai Hub 2", "Delhi DC East", "Hyderabad Lab 1"
    };

    public static void main(String[] args) throws Exception {
        SimulatorConfig config = SimulatorConfig.fromEnv();
        PlatformHttpClient client = new PlatformHttpClient(config.platformBaseUrl());

        System.out.println("Starting Device Simulator -> " + config.platformBaseUrl()
                + " devices=" + config.deviceCount() + " intervalMs=" + config.intervalMs());

        List<SimulatedDevice> devices = new ArrayList<>();
        for (int i = 0; i < config.deviceCount(); i++) {
            String id = i < SAMPLE_IDS.length ? SAMPLE_IDS[i] : "dev-sim-" + String.format("%02d", i + 1);
            String name = i < SAMPLE_NAMES.length ? SAMPLE_NAMES[i] : "Simulated Device " + (i + 1);
            String loc = i < SAMPLE_LOCATIONS.length ? SAMPLE_LOCATIONS[i] : "Remote Site " + (i + 1);
            SimulatedDevice device = new SimulatedDevice(id, name, loc, config.bufferDir(), client, config);
            device.registerSafely();
            devices.add(device);
        }

        int tick = 0;
        while (config.maxTicks() <= 0 || tick < config.maxTicks()) {
            for (int i = 0; i < devices.size(); i++) {
                boolean allowOutage = (i == 0);
                devices.get(i).tick(tick, allowOutage);
            }
            tick++;
            Thread.sleep(config.intervalMs());
        }

        System.out.println("Device simulator finished after " + tick + " ticks.");
    }
}
