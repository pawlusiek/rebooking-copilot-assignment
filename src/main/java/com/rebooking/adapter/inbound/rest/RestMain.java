package com.rebooking.adapter.inbound.rest;

import com.rebooking.adapter.outbound.fx.ConfigFxRateAdapter;
import com.rebooking.adapter.outbound.json.JsonBookingSource;
import com.rebooking.adapter.outbound.json.JsonFareFeedSource;
import com.rebooking.application.ReviewBookingsService;
import com.rebooking.application.port.outbound.FareFeedSource;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.PolicyConfig;
import com.rebooking.domain.service.RecommendationEngine;

import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Starts the REST adapter. Usage: {@code RestMain [port] [fares_feed.json] [pnrs.json]}
 * (defaults: 8080, the fixture fare feed, the fixture bookings used by {@code GET /recommendations}).
 *
 * <p>The fare snapshot is read once at start-up and kept for the life of the process; a real
 * deployment would refresh it on a schedule.
 */
public final class RestMain {

    private RestMain() {
    }

    public static void main(String[] args) throws InterruptedException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        Path faresFile = Path.of(args.length > 1 ? args[1] : "fixtures/fares_feed.json");
        Path pnrsFile = Path.of(args.length > 2 ? args[2] : "fixtures/pnrs.json");
        try {
            FareFeed snapshot = new JsonFareFeedSource(faresFile).load();
            FareFeedSource fares = () -> snapshot;
            ReviewBookingsService service = new ReviewBookingsService(new JsonBookingSource(pnrsFile), fares,
                    new RecommendationEngine(PolicyConfig.defaults(), ConfigFxRateAdapter.stub()));
            RecommendationRestServer server = new RecommendationRestServer(port, service, fares);
            server.start();
            System.out.println("Rebooking Copilot listening on http://localhost:" + server.port()
                    + "  (fare snapshot " + snapshot.capturedAt() + ", " + snapshot.offers().size() + " offers)");
            System.out.println("  GET  /health");
            System.out.println("  POST /recommendations[?all=true]   body: a booking, an array, or {\"pnrs\": [...]}");
            System.out.println("  GET  /recommendations              reviews " + pnrsFile);
            Thread.currentThread().join();
        } catch (UncheckedIOException | IllegalArgumentException | IllegalStateException e) {
            System.err.println("Cannot start: " + e.getMessage());
            System.exit(1);
        }
    }
}
