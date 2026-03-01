package com.example.client;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
<parameter name="file_text">package com.example.client;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Exponential backoff reconnect manager.
 *
 * Attempt 1 →  2s
 * Attempt 2 →  4s
 * Attempt 3 →  8s
 * ...capped at 60s, max 10 attempts
 *
 * On reconnect the client must re-POST to get a fresh token
 * (original token was single-use and is now consumed).
 */
public class ReconnectManager {

    private static final int BASE_DELAY_SECONDS = 2;
    private static final int MAX_DELAY_SECONDS  = 60;
    private static final int MAX_ATTEMPTS       = 10;

    private final ScheduledExecutorService scheduler =
        Executors.newSingleThreadScheduledExecutor();

    private final AtomicInteger attempts = new AtomicInteger(0);
    private ScheduledFuture<?>  pending;
    private volatile boolean    stopped;

    public void scheduleReconnect(Runnable reconnectTask) {
        if (stopped) return;

        int attempt = attempts.incrementAndGet();
        if (attempt > MAX_ATTEMPTS) {
            System.err.println("[Reconnect] Max attempts (" + MAX_ATTEMPTS + ") — giving up");
            return;
        }

        long delay = Math.min(
            (long) (BASE_DELAY_SECONDS * Math.pow(2, attempt - 1)),
            MAX_DELAY_SECONDS
        );
        System.out.printf("[Reconnect] Attempt %d/%d in %ds%n", attempt, MAX_ATTEMPTS, delay);

        pending = scheduler.schedule(() -> {
            try {
                reconnectTask.run();
            } catch (Exception e) {
                System.err.println("[Reconnect] Attempt " + attempt + " failed: " + e.getMessage());
                scheduleReconnect(reconnectTask);
            }
        }, delay, TimeUnit.SECONDS);
    }

    public void reset() {
        attempts.set(0);
        System.out.println("[Reconnect] Connected — backoff reset");
    }

    public void stop() {
        stopped = true;
        if (pending != null) pending.cancel(false);
        scheduler.shutdown();
    }
}
