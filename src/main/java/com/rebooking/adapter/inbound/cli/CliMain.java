package com.rebooking.adapter.inbound.cli;

import com.rebooking.adapter.outbound.fx.ConfigFxRateAdapter;
import com.rebooking.adapter.outbound.json.JsonBookingSource;
import com.rebooking.adapter.outbound.json.JsonFareFeedSource;
import com.rebooking.adapter.outbound.json.JsonRecommendationSink;
import com.rebooking.application.ReviewBookingsService;
import com.rebooking.application.port.inbound.ReviewBookingsUseCase;
import com.rebooking.domain.model.PolicyConfig;
import com.rebooking.domain.model.Recommendation;
import com.rebooking.domain.model.Decision;
import com.rebooking.domain.service.RecommendationEngine;

import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.math.BigDecimal;

/**
 * Command-line entry point (driving adapter). Wires the prototype together: JSON files in, a
 * deterministic engine with stub exchange rates, JSON on stdout, a human summary on stderr.
 *
 * <p>Exit codes: 0 success, 1 unreadable or invalid input, 2 wrong usage.
 */
public final class CliMain {

    private static final String DEFAULT_BOOKINGS = "fixtures/pnrs.json";
    private static final String DEFAULT_FARES = "fixtures/fares_feed.json";
    private static final int PER_BOOKING_LIMIT = 20;

    private CliMain() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        boolean pretty = Arrays.asList(args).contains("--pretty");
        boolean all = Arrays.asList(args).contains("--all");
        String[] files = Arrays.stream(args).filter(a -> !a.startsWith("--")).toArray(String[]::new);
        if (files.length != 0 && files.length != 2) {
            err.println("Usage: CliMain [--pretty] [--all] [<pnrs.json> <fares_feed.json>]  (defaults: " + DEFAULT_BOOKINGS + " " + DEFAULT_FARES + ")");
            return 2;
        }
        Path bookingsFile = Path.of(files.length == 2 ? files[0] : DEFAULT_BOOKINGS);
        Path faresFile = Path.of(files.length == 2 ? files[1] : DEFAULT_FARES);
        try {
            PolicyConfig policy = PolicyConfig.defaults();
            ReviewBookingsUseCase useCase = new ReviewBookingsService(
                    new JsonBookingSource(bookingsFile),
                    new JsonFareFeedSource(faresFile),
                    new RecommendationEngine(policy, ConfigFxRateAdapter.stub()));
            List<Recommendation> recommendations = useCase.reviewAll();
            // The JSON result carries the recommendations (REBOOK, NEEDS_REVIEW) in full detail.
            // Bookings we decided to leave alone are only explained in the log (stderr), unless --all.
            List<Recommendation> reported = all ? recommendations
                    : recommendations.stream().filter(r -> r.decision() != Decision.DO_NOT_REBOOK).toList();
            new JsonRecommendationSink(out, pretty).write(reported);
            logSkipped(recommendations, all, err);
            summarize(recommendations, err);
            return 0;
        } catch (UncheckedIOException | IllegalArgumentException e) {
            err.println("Input error: " + e.getMessage());
            return 1;
        }
    }

    /** One log line per booking that is not in the JSON result, with the reason each offer was dropped. */
    private static void logSkipped(List<Recommendation> recommendations, boolean all, PrintStream err) {
        if (all) {
            return;
        }
        for (Recommendation r : recommendations) {
            if (r.decision() != Decision.DO_NOT_REBOOK) {
                continue;
            }
            StringBuilder line = new StringBuilder("KEEP ").append(r.pnr()).append(": ").append(r.reasons().get(0));
            r.rejectedOffers().forEach(o -> line.append(" | ").append(o.offerId()).append(": ").append(o.reason()));
            err.println(line);
        }
    }

    private static void summarize(List<Recommendation> recommendations, PrintStream err) {
        Map<String, BigDecimal> savedByCurrency = new TreeMap<>();
        Map<Decision, Integer> byDecision = new EnumMap<>(Decision.class);
        int autoEligible = 0;
        err.println();
        boolean perBooking = recommendations.size() <= PER_BOOKING_LIMIT;
        for (Recommendation r : recommendations) {
            if (perBooking) {
                String net = r.savings() == null ? "-" : r.savings().netSaving().toString();
                err.printf("%-8s %-14s %-9s net %-14s confidence %-6s auto %s%n", r.pnr(), r.decision(),
                        r.chosenOfferId() == null ? "-" : r.chosenOfferId(), net, r.confidence(), r.autoEligible() ? "yes" : "no");
            }
            byDecision.merge(r.decision(), 1, Integer::sum);
            autoEligible += r.autoEligible() ? 1 : 0;
            if (r.decision() == Decision.REBOOK) {
                savedByCurrency.merge(r.savings().netSaving().currency().getCurrencyCode(),
                        r.savings().netSaving().amount(), BigDecimal::add);
            }
        }
        err.println("Bookings reviewed: " + recommendations.size() + " " + byDecision + ", automatic-eligible: " + autoEligible);
        err.println("Estimated net saving from REBOOK recommendations: "
                + (savedByCurrency.isEmpty() ? "none" : savedByCurrency));
    }
}
