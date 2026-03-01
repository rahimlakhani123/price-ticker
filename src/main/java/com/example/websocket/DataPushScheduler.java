package com.example.websocket;

import com.example.websocket.message.ServerMessage;
import jakarta.websocket.Session;

import java.nio.ByteBuffer;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Scheduled push engine — fires every 5 seconds per active topic.
 *
 * Per registered session:
 *   1. Generate XML filtered to that session's tickers
 *   2. GZIP compress
 *   3. Send FrameStart  (via ServerMessageEncoder → JSON text frame)
 *   4. Send binary chunks (64KB each, bypass encoder — raw binary frames)
 *   5. Send FrameEnd    (via ServerMessageEncoder → JSON text frame)
 *
 * getBasicRemote() is used throughout — synchronous, guarantees ordering
 * of FrameStart → chunks → FrameEnd on the wire.
 */
public class DataPushScheduler {

    public static final DataPushScheduler INSTANCE = new DataPushScheduler();
    private DataPushScheduler() {}

    private static final int INTERVAL_SECONDS = 5;
    private static final int CHUNK_SIZE       = 64 * 1024; // 64 KB

    private final ScheduledExecutorService executor =
        Executors.newScheduledThreadPool(2);

    private final TopicRegistry registry = TopicRegistry.INSTANCE;

    // Topics already scheduled — startIfNeeded is idempotent
    private final Set<String> scheduledTopics = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public void startIfNeeded(String topic) {
        if (scheduledTopics.add(topic)) {
            executor.scheduleAtFixedRate(
                () -> push(topic), 0, INTERVAL_SECONDS, TimeUnit.SECONDS
            );
            System.out.println("[Scheduler] Started push for topic: " + topic);
        }
    }

    private void push(String topic) {
        Set<TopicRegistry.Registration> registrations = registry.getRegistrations(topic);
        if (registrations.isEmpty()) return;

        for (TopicRegistry.Registration reg : registrations) {
            if (!reg.session().isOpen()) {
                registry.unregister(reg.session());
                continue;
            }
            pushToSession(reg);
        }
    }

    private void pushToSession(TopicRegistry.Registration reg) {
        try {
            Session session = reg.session();

            // 1. Generate XML for this client's tickers only
            String xml = XmlDataGenerator.generate(reg.topic(), reg.tickers());

            // 2. GZIP compress — XML compresses ~80%
            byte[] compressed = CompressionUtil.compress(xml);
            int totalChunks   = (int) Math.ceil((double) compressed.length / CHUNK_SIZE);

            System.out.printf(
                "[Scheduler] → session=%s tickers=%d raw=%,d compressed=%,d chunks=%d%n",
                session.getId(), reg.tickers().size(),
                xml.length(), compressed.length, totalChunks
            );

            // 3. FrameStart — goes through ServerMessageEncoder → JSON text frame
            session.getBasicRemote().sendObject(
                new ServerMessage.FrameStart(reg.topic(), totalChunks, compressed.length)
            );

            // 4. Binary chunks — bypass encoder, raw binary frames, ordered by sendBinary
            for (int i = 0; i < totalChunks; i++) {
                int    from  = i * CHUNK_SIZE;
                int    to    = Math.min(from + CHUNK_SIZE, compressed.length);
                byte[] chunk = new byte[to - from];
                System.arraycopy(compressed, from, chunk, 0, chunk.length);
                session.getBasicRemote().sendBinary(ByteBuffer.wrap(chunk));
            }

            // 5. FrameEnd — goes through ServerMessageEncoder → JSON text frame
            session.getBasicRemote().sendObject(
                new ServerMessage.FrameEnd(reg.topic(), totalChunks)
            );

        } catch (Exception e) {
            System.err.println("[Scheduler] Push failed for "
                + reg.session().getId() + ": " + e.getMessage());
            registry.unregister(reg.session());
        }
    }

    public void shutdown() {
        executor.shutdown();
    }
}
