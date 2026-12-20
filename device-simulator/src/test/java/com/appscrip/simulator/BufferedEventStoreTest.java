package com.appscrip.simulator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BufferedEventStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void appendsReadsInOrderAndClearsOfflineBuffer() throws Exception {
        BufferedEventStore store = new BufferedEventStore(tempDir.resolve("dev-1.jsonl"), 10);

        store.append(Map.of("eventId", "e-1", "seq", 1));
        store.append(Map.of("eventId", "e-2", "seq", 2));

        List<Map<String, Object>> events = store.readAll();
        assertEquals(2, events.size());
        assertEquals("e-1", events.get(0).get("eventId"));
        assertEquals("e-2", events.get(1).get("eventId"));

        store.clear();
        assertEquals(0, store.size());
    }

    @Test
    void evictsOldestEventsWhenMaxCapacityReached() throws Exception {
        BufferedEventStore store = new BufferedEventStore(tempDir.resolve("dev-ring.jsonl"), 2);

        store.append(Map.of("eventId", "e-1"));
        store.append(Map.of("eventId", "e-2"));
        store.append(Map.of("eventId", "e-3"));

        List<Map<String, Object>> events = store.readAll();
        assertEquals(2, events.size());
        assertEquals("e-2", events.get(0).get("eventId"));
        assertEquals("e-3", events.get(1).get("eventId"));
    }
}
