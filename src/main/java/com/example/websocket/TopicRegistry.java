package com.example.websocket;

import jakarta.websocket.Session;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton — tracks active WebSocket sessions and their ticker subscriptions.
 *
 * A session enters this registry when the WebSocket handshake succeeds and
 * the token is claimed. It is removed when the session closes or errors.
 */
public class TopicRegistry {

    public static final TopicRegistry INSTANCE = new TopicRegistry();
    private TopicRegistry() {}

    // ── Known tickers — shared with REST validation layer ────────────────────

    public static final Set<String> KNOWN_TICKERS = Set.of(
        "AAPL", "GOOG", "MSFT", "AMZN", "META",
        "TSLA", "NVDA", "JPM",  "BAC",  "GS"
    );

    /** Static helper — used by both REST and WebSocket layers for validation. */
    public static Set<String> findUnknown(Set<String> requested) {
        Set<String> unknown = ConcurrentHashMap.newKeySet();
        for (String t : requested) {
            if (!KNOWN_TICKERS.contains(t)) unknown.add(t);
        }
        return unknown;
    }

    // ── Active session registry ───────────────────────────────────────────────

    /** Per-session registration details. */
    public record Registration(Session session, String topic, Set<String> tickers) {}

    // session ID → registration
    private final Map<String, Registration> registrations = new ConcurrentHashMap<>();

    // topic → session IDs subscribed to it
    private final Map<String, Set<String>> topicIndex = new ConcurrentHashMap<>();

    // ── Register / Unregister ─────────────────────────────────────────────────

    public void register(Session session, String topic, Set<String> tickers) {
        Registration reg = new Registration(session, topic, Set.copyOf(tickers));
        registrations.put(session.getId(), reg);
        topicIndex.computeIfAbsent(topic, k -> ConcurrentHashMap.newKeySet())
                  .add(session.getId());
        System.out.printf("[Registry] Registered session=%s topic=%s tickers=%d%n",
            session.getId(), topic, tickers.size());
    }

    public void unregister(Session session) {
        Registration reg = registrations.remove(session.getId());
        if (reg != null) {
            Set<String> ids = topicIndex.get(reg.topic());
            if (ids != null) {
                ids.remove(session.getId());
                if (ids.isEmpty()) topicIndex.remove(reg.topic());
            }
            System.out.println("[Registry] Unregistered session=" + session.getId());
        }
    }

    // ── Query ─────────────────────────────────────────────────────────────────

    /**
     * Returns all active registrations for a topic.
     * Called by DataPushScheduler every 5 seconds.
     */
    public Set<Registration> getRegistrations(String topic) {
        Set<String> ids = topicIndex.getOrDefault(topic, Set.of());
        Set<Registration> result = ConcurrentHashMap.newKeySet();
        for (String id : ids) {
            Registration reg = registrations.get(id);
            if (reg != null) result.add(reg);
        }
        return result;
    }

    public Set<String> getTopics()     { return topicIndex.keySet(); }
    public int count(String topic)     { return topicIndex.getOrDefault(topic, Set.of()).size(); }
}
