package com.example.store;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * In-memory store mapping session tokens to subscription details.
 *
 * Lifecycle:
 *   1. Client POSTs tickers → store.create() returns a token
 *   2. Client opens WebSocket with token in URL
 *   3. PriceSocket calls store.claim() — retrieves and removes the token
 *   4. If token expires before WebSocket connects, it is cleaned up automatically
 *
 * Tokens are single-use — claimed once by the WebSocket handshake, then removed.
 */
public class SubscriptionStore {

    public static final SubscriptionStore INSTANCE = new SubscriptionStore();
    private SubscriptionStore() {
        // Clean up expired unclaimed tokens every 60 seconds
        Executors.newSingleThreadScheduledExecutor()
            .scheduleAtFixedRate(this::evictExpired, 60, 60, TimeUnit.SECONDS);
    }

    /** How long a token is valid before it must be used. */
    public static final int TOKEN_TTL_SECONDS = 300; // 5 minutes

    /**
     * Immutable subscription details stored against a token.
     */
    public record Subscription(
        String      token,
        String      topic,
        Set<String> tickers,
        Instant     expiresAt
    ) {
        public boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    // token → subscription (pending — not yet claimed by a WebSocket)
    private final Map<String, Subscription> pending = new ConcurrentHashMap<>();

    // ── Create ────────────────────────────────────────────────────────────────

    /**
     * Creates a new subscription and returns its token.
     * Called by SubscriptionResource on HTTP POST.
     */
    public Subscription create(String topic, Set<String> tickers) {
        String token = UUID.randomUUID().toString();
        Subscription sub = new Subscription(
            token,
            topic,
            Set.copyOf(tickers),
            Instant.now().plusSeconds(TOKEN_TTL_SECONDS)
        );
        pending.put(token, sub);
        System.out.printf("[Store] Created token=%s topic=%s tickers=%d expires=%s%n",
            token, topic, tickers.size(), sub.expiresAt());
        return sub;
    }

    // ── Claim ─────────────────────────────────────────────────────────────────

    /**
     * Claims a token — retrieves and removes it from the pending map.
     * Called by PriceSocket on WebSocket open.
     *
     * @return the subscription, or null if token not found or expired
     */
    public Subscription claim(String token) {
        Subscription sub = pending.remove(token);
        if (sub == null) {
            System.err.println("[Store] Token not found: " + token);
            return null;
        }
        if (sub.isExpired()) {
            System.err.println("[Store] Token expired: " + token);
            return null;
        }
        System.out.printf("[Store] Claimed token=%s topic=%s tickers=%d%n",
            token, sub.topic(), sub.tickers().size());
        return sub;
    }

    // ── Cleanup ───────────────────────────────────────────────────────────────

    private void evictExpired() {
        int before = pending.size();
        pending.entrySet().removeIf(e -> e.getValue().isExpired());
        int removed = before - pending.size();
        if (removed > 0) {
            System.out.println("[Store] Evicted " + removed + " expired token(s)");
        }
    }

    public int pendingCount() { return pending.size(); }
}
