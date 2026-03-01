package com.example.client;

import com.example.websocket.message.ServerMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.websocket.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * Java WebSocket client for the price ticker service.
 *
 * Full flow:
 *   1. HTTP POST /api/subscriptions  — register tickers, receive token + wsUrl
 *   2. WebSocket connect to wsUrl    — server looks up token, starts pushing
 *   3. Receive FrameStart → binary chunks → FrameEnd
 *   4. ChunkAssembler reassembles + decompresses → XML
 *   5. onXmlReceived() called with decompressed XML
 *   6. On unexpected disconnect → re-POST for fresh token → reconnect
 *
 * Override onXmlReceived() to process the XML payload.
 */
@ClientEndpoint
public class PriceClient {

    private static final ObjectMapper  MAPPER      = new ObjectMapper();
    private static final HttpClient    HTTP        = HttpClient.newHttpClient();
    private static final String        REST_URL    = "http://localhost:8080/api/subscriptions";
    private static final String        WS_BASE_URL = "ws://localhost:8080/ws/prices/";

    private final String           topic;
    private final List<String>     tickers;
    private final ChunkAssembler   assembler;
    private final ReconnectManager reconnectManager;

    private Session session;

    public PriceClient(String topic, String... tickers) {
        this.topic            = topic;
        this.tickers          = List.of(tickers);
        this.assembler        = new ChunkAssembler();
        this.reconnectManager = new ReconnectManager();
    }

    // ── Entry point ───────────────────────────────────────────────────────────

    /**
     * Step 1: POST tickers to REST endpoint → get token.
     * Step 2: Open WebSocket with token in URL.
     */
    public void start() {
        try {
            String token = postSubscription();
            connectWebSocket(WS_BASE_URL + token);
        } catch (Exception e) {
            System.err.println("[Client] Start failed: " + e.getMessage());
            reconnectManager.scheduleReconnect(this::start);
        }
    }

    // ── Step 1: HTTP POST ─────────────────────────────────────────────────────

    private String postSubscription() throws Exception {
        // Build JSON body: {"topic":"prices","tickers":["AAPL","GOOG",...]}
        String body = MAPPER.writeValueAsString(new SubscriptionRequest(topic, tickers));

        System.out.println("[Client] POST " + REST_URL);
        System.out.println("[Client] Body: " + body);

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(REST_URL))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();

        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 201) {
            throw new RuntimeException("POST failed: HTTP " + response.statusCode()
                + " — " + response.body());
        }

        JsonNode json  = MAPPER.readTree(response.body());
        String   token = json.get("token").asText();

        System.out.println("[Client] Token received: " + token);
        System.out.println("[Client] Subscribed to:  " + json.get("tickers"));

        return token;
    }

    // ── Step 2: WebSocket connect ─────────────────────────────────────────────

    private void connectWebSocket(String wsUrl) throws Exception {
        WebSocketContainer container = ContainerProvider.getWebSocketContainer();
        container.setDefaultMaxBinaryMessageBufferSize(512 * 1024);
        container.setDefaultMaxTextMessageBufferSize(64  * 1024);
        System.out.println("[Client] Connecting WebSocket: " + wsUrl);
        container.connectToServer(this, URI.create(wsUrl));
    }

    // ── WebSocket lifecycle ───────────────────────────────────────────────────

    @OnOpen
    public void onOpen(Session session) {
        this.session = session;
        reconnectManager.reset();
        System.out.println("[Client] WebSocket connected — session: " + session.getId());
    }

    @OnClose
    public void onClose(Session session, CloseReason reason) {
        System.out.println("[Client] Disconnected: "
            + reason.getCloseCode() + " " + reason.getReasonPhrase());

        if (reason.getCloseCode() != CloseReason.CloseCodes.NORMAL_CLOSURE) {
            // Re-POST to get a fresh token, then reconnect
            // (original token is single-use — already consumed)
            reconnectManager.scheduleReconnect(this::start);
        }
    }

    @OnError
    public void onError(Session session, Throwable error) {
        System.err.println("[Client] Error: " + error.getMessage());
        // @OnClose fires after this — reconnect logic lives there
    }

    // ── Text frames — server control messages ─────────────────────────────────

    @OnMessage
    public void onText(String raw, Session session) {
        try {
            ServerMessage msg = MAPPER.readValue(raw, ServerMessage.class);
            System.out.println("[Client] ← " + msg.getClass().getSimpleName());

            switch (msg) {
                case ServerMessage.Connected m ->
                    System.out.printf("[Client] Connected: topic=%s tickers=%d interval=%ds%n",
                        m.topic(), m.tickerCount(), m.intervalSeconds());

                case ServerMessage.FrameStart m ->
                    assembler.start(m.topic(), m.chunks(), m.size());

                case ServerMessage.FrameEnd m -> {
                    String xml = assembler.finish();
                    if (xml != null) onXmlReceived(xml);
                }

                case ServerMessage.Error m -> {
                    System.err.println("[Client] Server error: " + m.message());
                    // Server will close after sending an error
                }
            }
        } catch (Exception e) {
            System.err.println("[Client] Failed to parse server message: " + raw
                + " — " + e.getMessage());
        }
    }

    // ── Binary frames — GZIP chunks ───────────────────────────────────────────

    @OnMessage
    public void onBinary(byte[] data, Session session) {
        if (assembler.isActive()) {
            assembler.addChunk(data);
        } else {
            System.err.println("[Client] Binary frame received but no active assembly — ignoring");
        }
    }

    // ── Override to process received XML ──────────────────────────────────────

    protected void onXmlReceived(String xml) {
        System.out.println("[Client] ✓ XML received: " + xml.length() + " chars");
        System.out.println("[Client] Preview: " + xml.substring(0, Math.min(300, xml.length())));
    }

    // ── Shutdown ──────────────────────────────────────────────────────────────

    public void stop() {
        reconnectManager.stop();
        if (session != null && session.isOpen()) {
            try {
                session.close(new CloseReason(
                    CloseReason.CloseCodes.NORMAL_CLOSURE, "Client shutting down"));
            } catch (Exception e) {
                System.err.println("[Client] Close error: " + e.getMessage());
            }
        }
    }

    // ── Internal request model ────────────────────────────────────────────────

    private record SubscriptionRequest(String topic, List<String> tickers) {}
}
