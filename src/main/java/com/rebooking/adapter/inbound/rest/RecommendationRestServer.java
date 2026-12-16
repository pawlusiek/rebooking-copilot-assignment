package com.rebooking.adapter.inbound.rest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rebooking.adapter.json.RecommendationJson;
import com.rebooking.adapter.outbound.json.JsonBookingSource;
import com.rebooking.application.port.inbound.ReviewBookingsUseCase;
import com.rebooking.application.port.outbound.FareFeedSource;
import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.Decision;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.Recommendation;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A thin, stateless HTTP front for the same use case the CLI drives.
 *
 * <ul>
 *   <li>{@code GET /health}: liveness plus the age of the fare snapshot in use.
 *   <li>{@code POST /recommendations}: body is one booking, an array of bookings, or {@code {"pnrs": [...]}}
 *       (the fixture shape). Returns the recommendations; bookings we leave alone are only logged,
 *       unless {@code ?all=true}.
 *   <li>{@code GET /recommendations}: reviews the bookings the server was started with.
 *   <li>{@code GET /recommendations/{pnr}}: the recommendation for one of those bookings, whatever the decision;
 *       404 if there is no such booking.
 * </ul>
 *
 * No state is kept between calls; the fare snapshot is whatever the {@link FareFeedSource} returns.
 */
public final class RecommendationRestServer implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(RecommendationRestServer.class.getName());
    private static final String JSON = "application/json; charset=utf-8";

    private final HttpServer server;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final ReviewBookingsUseCase useCase;
    private final FareFeedSource fares;
    private final ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    /** Binds to the given port (0 picks a free one) on all local interfaces; call {@link #start()} to serve. */
    public RecommendationRestServer(int port, ReviewBookingsUseCase useCase, FareFeedSource fares) {
        this.useCase = useCase;
        this.fares = fares;
        try {
            this.server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot listen on port " + port + ": " + e.getMessage(), e);
        }
        server.createContext("/health", exchange -> handle(exchange, this::health));
        server.createContext("/recommendations", exchange -> handle(exchange, this::recommendations));
        server.setExecutor(executor);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    // ---- handlers ----

    private interface Handler {
        Response handle(HttpExchange exchange) throws IOException;
    }

    private record Response(int status, JsonNode body) {
    }

    private static final class HttpError extends RuntimeException {
        private final int status;

        HttpError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private void handle(HttpExchange exchange, Handler handler) throws IOException {
        Response response;
        try {
            response = handler.handle(exchange);
        } catch (HttpError e) {
            response = new Response(e.status, error(e.getMessage()));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Request failed: " + e, e);
            response = new Response(500, error("Internal error: " + e.getClass().getSimpleName()));
        }
        byte[] bytes = mapper.writeValueAsBytes(response.body());
        exchange.getResponseHeaders().set("Content-Type", JSON);
        exchange.sendResponseHeaders(response.status(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private Response health(HttpExchange exchange) {
        requireMethod(exchange, "GET");
        FareFeed feed = fares.load();
        ObjectNode body = mapper.createObjectNode();
        body.put("status", "UP");
        body.put("fareFeedCapturedAt", feed.capturedAt().toString());
        body.put("offers", feed.offers().size());
        return new Response(200, body);
    }

    private Response recommendations(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String pnr = pnrFromPath(exchange);
        if (pnr != null) {
            return recommendationFor(method, pnr);
        }
        boolean all ="true".equalsIgnoreCase(queryParameter(exchange, "all"));
        List<Recommendation> reviewed;
        if (method.equals("GET")) {
            reviewed = useCase.reviewAll();
        } else if (method.equals("POST")) {
            reviewed = new ArrayList<>();
            for (Booking booking : parseBookings(exchange)) {
                reviewed.add(useCase.review(booking));
            }
        } else {
            throw new HttpError(405, "Use GET or POST on /recommendations");
        }

        List<Recommendation> returned = new ArrayList<>();
        for (Recommendation r : reviewed) {
            if (all || r.decision() != Decision.DO_NOT_REBOOK) {
                returned.add(r);
            } else {
                LOG.log(System.Logger.Level.INFO, "KEEP " + r.pnr() + ": " + r.reasons().get(0)
                        + r.rejectedOffers().stream().map(o -> " | " + o.offerId() + ": " + o.reason()).reduce("", String::concat));
            }
        }
        ObjectNode body = mapper.createObjectNode();
        body.put("fareFeedCapturedAt", fares.load().capturedAt().toString());
        body.put("reviewed", reviewed.size());
        body.put("returned", returned.size());
        body.set("recommendations", RecommendationJson.toJson(returned));
        return new Response(200, body);
    }

    /** One booking by reservation code. Always returns its result, including DO_NOT_REBOOK, because it was asked for. */
    private Response recommendationFor(String method, String pnr) {
        if (!method.equals("GET")) {
            throw new HttpError(405, "Use GET on /recommendations/" + pnr);
        }
        Recommendation r = useCase.reviewByPnr(pnr)
                .orElseThrow(() -> new HttpError(404, "No booking with reservation code " + pnr));
        return new Response(200, RecommendationJson.toJson(r));
    }

    /** The reservation code in {@code /recommendations/{pnr}}, or null for plain {@code /recommendations}. */
    private static String pnrFromPath(HttpExchange exchange) {
        String rest = exchange.getRequestURI().getPath().substring("/recommendations".length());
        if (rest.startsWith("/")) {
            rest = rest.substring(1);
        }
        return rest.isEmpty() ? null : rest;
    }

    // ---- request parsing ----

    private List<Booking> parseBookings(HttpExchange exchange) throws IOException {
        byte[] raw = exchange.getRequestBody().readAllBytes();
        if (raw.length == 0) {
            throw new HttpError(400, "The request body is empty; send a booking, an array of bookings, or {\"pnrs\": [...]}");
        }
        JsonNode root;
        try {
            root = mapper.readTree(new String(raw, StandardCharsets.UTF_8));
        } catch (JsonProcessingException e) {
            throw new HttpError(400, "The body is not valid JSON: " + e.getOriginalMessage());
        }
        JsonNode list = root.isArray() ? root : root.has("pnrs") ? root.get("pnrs") : null;
        List<JsonNode> nodes = new ArrayList<>();
        if (list != null) {
            if (!list.isArray()) {
                throw new HttpError(400, "'pnrs' must be an array");
            }
            list.forEach(nodes::add);
        } else if (root.isObject()) {
            nodes.add(root);
        } else {
            throw new HttpError(400, "Expected a booking object, an array of bookings, or {\"pnrs\": [...]}");
        }
        List<Booking> bookings = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            try {
                bookings.add(JsonBookingSource.parse(nodes.get(i)));
            } catch (RuntimeException e) {
                throw new HttpError(400, "Booking #" + i + " is invalid: " + e.getMessage());
            }
        }
        return bookings;
    }

    private static void requireMethod(HttpExchange exchange, String expected) {
        if (!exchange.getRequestMethod().equals(expected)) {
            throw new HttpError(405, "Use " + expected + " on " + exchange.getRequestURI().getPath());
        }
    }

    private static String queryParameter(HttpExchange exchange, String name) {
        String query = exchange.getRequestURI().getRawQuery();
        if (query == null) {
            return null;
        }
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv[0].equals(name)) {
                return kv.length == 2 ? kv[1] : "";
            }
        }
        return null;
    }

    private ObjectNode error(String message) {
        return mapper.createObjectNode().put("error", message);
    }
}
