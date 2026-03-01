package com.example.resource;

import com.example.store.SubscriptionStore;
import com.example.store.SubscriptionStore.Subscription;
import com.example.websocket.TopicRegistry;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * REST endpoint — clients POST their ticker subscription here before opening WebSocket.
 *
 * POST /api/subscriptions
 * {
 *   "topic":   "prices",
 *   "tickers": ["AAPL", "GOOG", "MSFT"]
 * }
 *
 * Response 201:
 * {
 *   "token":     "550e8400-e29b-41d4-a716-446655440000",
 *   "wsUrl":     "ws://localhost:8080/ws/prices/550e8400-e29b-41d4-a716-446655440000",
 *   "topic":     "prices",
 *   "tickers":   ["AAPL", "GOOG", "MSFT"],
 *   "expiresIn": 300
 * }
 *
 * Response 400: validation failure — unknown topic or tickers
 */
@Path("/subscriptions")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class SubscriptionResource {

    private static final SubscriptionStore store  = SubscriptionStore.INSTANCE;
    private static final Set<String> ALLOWED_TOPICS = Set.of("prices", "orders", "news");

    // ── Request / Response models ─────────────────────────────────────────────

    public record SubscriptionRequest(String topic, List<String> tickers) {}

    public record SubscriptionResponse(
        String       token,
        String       wsUrl,
        String       topic,
        List<String> tickers,
        int          expiresIn
    ) {}

    public record ErrorResponse(String error, String detail) {}

    // ── POST /api/subscriptions ───────────────────────────────────────────────

    @POST
    public Response subscribe(SubscriptionRequest req, @jakarta.ws.rs.core.Context jakarta.ws.rs.core.UriInfo uriInfo) {

        // ── Validate request body ─────────────────────────────────────────────
        if (req == null) {
            return badRequest("Missing request body");
        }
        if (req.topic() == null || req.topic().isBlank()) {
            return badRequest("Field 'topic' is required");
        }
        if (!ALLOWED_TOPICS.contains(req.topic())) {
            return badRequest("Unknown topic: '" + req.topic()
                + "'. Allowed: " + ALLOWED_TOPICS);
        }
        if (req.tickers() == null || req.tickers().isEmpty()) {
            return badRequest("Field 'tickers' must contain at least one ticker");
        }

        // Normalise — trim and uppercase
        Set<String> tickers = req.tickers().stream()
            .map(String::trim)
            .map(String::toUpperCase)
            .filter(t -> !t.isEmpty())
            .collect(Collectors.toSet());

        // Validate against known tickers
        Set<String> unknown = TopicRegistry.findUnknown(tickers);
        if (!unknown.isEmpty()) {
            return badRequest("Unknown tickers: " + unknown
                + ". Known: " + TopicRegistry.KNOWN_TICKERS);
        }

        // ── Create subscription and return token ──────────────────────────────
        Subscription sub = store.create(req.topic(), tickers);

        String wsUrl = "ws://" + uriInfo.getBaseUri().getHost() + ":" + uriInfo.getBaseUri().getPort() + "/ws/" + req.topic() + "/" + sub.token();

        SubscriptionResponse body = new SubscriptionResponse(
            sub.token(),
            wsUrl,
            sub.topic(),
            List.copyOf(sub.tickers()),
            SubscriptionStore.TOKEN_TTL_SECONDS
        );

        System.out.printf("[REST] Subscription created token=%s topic=%s tickers=%d%n",
            sub.token(), sub.topic(), tickers.size());

        return Response.status(Response.Status.CREATED).entity(body).build();
    }

    // ── GET /api/subscriptions/tickers — list all known tickers ──────────────

    @GET
    @Path("/tickers")
    public Response knownTickers() {
        return Response.ok(Map.of(
            "knownTickers",  TopicRegistry.KNOWN_TICKERS,
            "allowedTopics", ALLOWED_TOPICS
        )).build();
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private Response badRequest(String detail) {
        return Response.status(Response.Status.BAD_REQUEST)
            .entity(new ErrorResponse("Bad Request", detail))
            .build();
    }
}
