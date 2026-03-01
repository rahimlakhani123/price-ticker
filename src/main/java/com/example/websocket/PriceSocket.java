package com.example.websocket;

import com.example.store.SubscriptionStore;
import com.example.store.SubscriptionStore.Subscription;
import com.example.websocket.message.ServerMessage;
import com.example.websocket.message.ServerMessageEncoder;
import jakarta.websocket.*;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;

/**
 * Price push WebSocket endpoint.
 *
 * URL: ws://localhost:8080/ws/prices/{token}
 *
 * The token is issued by POST /api/subscriptions. It carries the topic and
 * ticker list — no registration protocol needed over the WebSocket itself.
 *
 * Flow:
 *   1. Client connects with token in URL path
 *   2. @OnOpen claims the token from SubscriptionStore
 *   3. If valid → register session → start scheduler → send Connected
 *   4. If invalid/expired → send Error → close
 *   5. DataPushScheduler sends GZIP XML every 5s:
 *        FrameStart (JSON) → binary chunks → FrameEnd (JSON)
 *   6. Client has no commands to send — connection is receive-only
 *
 * Encoders:
 *   ServerMessageEncoder handles all outbound JSON text frames.
 *   Binary frames (GZIP chunks) bypass the encoder — sent via sendBinary().
 */
@ServerEndpoint(
    value    = "/ws/prices/{token}",
    encoders = { ServerMessageEncoder.class }
)
public class PriceSocket {

    private static final SubscriptionStore store     = SubscriptionStore.INSTANCE;
    private static final TopicRegistry     registry  = TopicRegistry.INSTANCE;
    private static final DataPushScheduler scheduler = DataPushScheduler.INSTANCE;

    private Session session;

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    @OnOpen
    public void onOpen(Session session, @PathParam("token") String token) {
        this.session = session;
        session.setMaxBinaryMessageBufferSize(512 * 1024);
        session.setMaxIdleTimeout(120_000);

        System.out.println("[PriceSocket] Connect attempt token=" + token
            + " session=" + session.getId());

        // Claim the token — validates and removes it from the pending store
        Subscription sub = store.claim(token);

        if (sub == null) {
            // Token not found or expired — reject immediately
            send(new ServerMessage.Error("Token not found or expired. POST /api/subscriptions first."));
            close(session, "Invalid token: " + token);
            return;
        }

        // Register session with its ticker list
        registry.register(session, sub.topic(), sub.tickers());

        // Start scheduler for this topic if not already running
        scheduler.startIfNeeded(sub.topic());

        // Confirm to client — push will begin within 5 seconds
        send(new ServerMessage.Connected(sub.topic(), sub.tickers().size(), 5));

        System.out.printf("[PriceSocket] Connected session=%s topic=%s tickers=%d%n",
            session.getId(), sub.topic(), sub.tickers().size());
    }

    @OnClose
    public void onClose(Session session, CloseReason reason) {
        System.out.println("[PriceSocket] Closed session=" + session.getId()
            + " reason=" + reason.getReasonPhrase());
        registry.unregister(session);
    }

    @OnError
    public void onError(Session session, Throwable error) {
        System.err.println("[PriceSocket] Error session=" + session.getId()
            + ": " + error.getMessage());
        registry.unregister(session);
    }

    // ── Client sends nothing — this is a receive-only connection ─────────────
    // Defensive handler in case client sends unexpected text

    @OnMessage
    public void onText(String message, Session session) {
        System.err.println("[PriceSocket] Unexpected text from " + session.getId()
            + ": " + message);
        send(new ServerMessage.Error("This connection is receive-only — server pushes data, client sends nothing"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void send(ServerMessage message) {
        if (session != null && session.isOpen()) {
            try {
                // sendObject triggers ServerMessageEncoder → JSON text frame
                session.getBasicRemote().sendObject(message);
            } catch (Exception e) {
                System.err.println("[PriceSocket] Send failed: " + e.getMessage());
            }
        }
    }

    private void close(Session session, String reason) {
        try {
            session.close(new CloseReason(
                CloseReason.CloseCodes.VIOLATED_POLICY, reason));
        } catch (Exception e) {
            System.err.println("[PriceSocket] Close failed: " + e.getMessage());
        }
    }
}
