package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.Confidence;
import com.rebooking.domain.model.Decision;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.FareOffer;
import com.rebooking.domain.model.FlightSegment;
import com.rebooking.domain.model.Money;
import com.rebooking.domain.model.PolicyConfig;
import com.rebooking.domain.model.Recommendation;
import com.rebooking.domain.model.Recommendation.FeeUsed;
import com.rebooking.domain.model.Recommendation.FxUsed;
import com.rebooking.domain.model.Recommendation.InconvenienceItem;
import com.rebooking.domain.model.Recommendation.RejectedOffer;
import com.rebooking.domain.model.Recommendation.SavingsBreakdown;
import com.rebooking.domain.model.RiskFlag;
import com.rebooking.domain.service.CurrencyConverter.Converted;
import com.rebooking.domain.service.InconvenienceModel.Assessment;
import com.rebooking.domain.service.OfferMatcher.MatchResult;
import com.rebooking.domain.service.SavingsCalculator.Savings;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The deterministic core: decides, for one booking, whether to rebook and to which offer.
 *
 * <p>Order of checks per offer: seats, hard limits, currency, net saving against the required
 * saving (base threshold plus inconvenience penalties), and only then fare-condition flags.
 * No language model takes part; every number is reproducible from the inputs.
 */
public final class RecommendationEngine implements Recommender {

    private final PolicyConfig config;
    private final OfferMatcher matcher = new OfferMatcher();
    private final CurrencyConverter converter;
    private final InconvenienceModel inconvenience;
    private final EquivalenceEvaluator equivalence = new EquivalenceEvaluator();
    private final SavingsCalculator calculator = new SavingsCalculator();

    public RecommendationEngine(PolicyConfig config, ExchangeRates rates) {
        this.config = config;
        this.converter = new CurrencyConverter(rates, config.fxBufferPercent());
        this.inconvenience = new InconvenienceModel(config);
    }

    /** An offer that passed seats, limits and currency, with everything needed to judge it. */
    private record Evaluated(FareOffer offer, Money price, FxUsed fx, Savings savings, List<InconvenienceItem> items,
                             Money base, Money penalty, Money required, Money margin, List<RiskFlag> flags) {
        boolean qualifies() {
            return !margin.isNegative();
        }

        boolean blocking() {
            return flags.stream().anyMatch(RiskFlag::isBlocking);
        }
    }

    private static final Comparator<Evaluated> BEST_FIRST = Comparator.comparing(Evaluated::margin).reversed()
            .thenComparing(e -> e.items().size())
            .thenComparing(e -> e.offer().offerId());

    @Override
    public Recommendation recommend(Booking booking, FareFeed feed) {
        Instant capturedAt = feed.capturedAt();
        MatchResult match = matcher.match(booking, feed);
        if (match.unsupportedItinerary()) {
            return new Recommendation(booking.pnr(), Decision.NEEDS_REVIEW, null, null, Confidence.LOW,
                    List.of(RiskFlag.UNSUPPORTED_ITINERARY),
                    List.of("The booking has " + booking.itinerary().size()
                            + " flight segments; only single-segment bookings are supported, so a human must review it."),
                    List.of(), null, null, false, List.of("Decision is NEEDS_REVIEW"), capturedAt);
        }

        List<RejectedOffer> rejected = new ArrayList<>(match.rejected());
        List<Evaluated> evaluated = new ArrayList<>();
        boolean anyMissingRate = false;
        for (FareOffer offer : match.candidates()) {
            Assessment assessment = inconvenience.assess(booking, offer);
            if (assessment.isRejected()) {
                rejected.add(new RejectedOffer(offer.offerId(), "Hard limit: " + String.join("; ", assessment.hardLimitViolations())));
                continue;
            }
            Optional<Converted> converted = converter.convert(offer.pricePerPassenger(), booking.currency());
            if (converted.isEmpty()) {
                anyMissingRate = true;
                rejected.add(new RejectedOffer(offer.offerId(), "No exchange rate "
                        + offer.pricePerPassenger().currency().getCurrencyCode() + " to "
                        + booking.currency().getCurrencyCode() + "; the price cannot be compared"));
                continue;
            }
            Savings savings = calculator.calculate(booking, converted.get().money());
            Money base = booking.ticket().totalPaid().percent(config.baseThresholdPercent());
            Money penalty = assessment.totalPenalty(booking.currency());
            Money required = base.plus(penalty);
            evaluated.add(new Evaluated(offer, converted.get().money(), converted.get().fxUsed(), savings,
                    assessment.items(), base, penalty, required, savings.net().minus(required),
                    equivalence.flags(booking, offer)));
        }

        List<Evaluated> clean = evaluated.stream().filter(e -> e.qualifies() && !e.blocking()).sorted(BEST_FIRST).toList();
        List<Evaluated> blocked = evaluated.stream().filter(e -> e.qualifies() && e.blocking()).sorted(BEST_FIRST).toList();
        boolean nearMiss = evaluated.stream().anyMatch(e -> !e.qualifies() && e.savings().net().isPositive());

        Evaluated chosen;
        Decision decision;
        if (!clean.isEmpty()) {
            chosen = clean.get(0);
            decision = Decision.REBOOK;
        } else if (!blocked.isEmpty()) {
            chosen = blocked.get(0);
            decision = Decision.NEEDS_REVIEW;
        } else {
            chosen = null;
            decision = anyMissingRate ? Decision.NEEDS_REVIEW : Decision.DO_NOT_REBOOK;
        }

        for (Evaluated e : evaluated) {
            if (e == chosen) {
                continue;
            }
            rejected.add(new RejectedOffer(e.offer().offerId(), rejectionReason(e, chosen)));
        }
        rejected.sort(Comparator.comparing(RejectedOffer::offerId));

        FeeUsed feeUsed = evaluated.isEmpty() ? null : new FeeUsed("EXISTING_TICKET",
                booking.ticket().changeFeePerPassenger(), evaluated.get(0).savings().changeFeeTotal());

        if (chosen == null) {
            List<String> reasons = new ArrayList<>();
            List<RiskFlag> flags = new ArrayList<>();
            if (decision == Decision.NEEDS_REVIEW) {
                flags.add(RiskFlag.MISSING_FX_RATE);
                reasons.add("An offer could not be compared because no exchange rate is available, so a human must review it.");
            } else if (match.candidates().isEmpty() && match.rejected().isEmpty()) {
                reasons.add("No offers are available for this route and date.");
            } else {
                reasons.add("No offer reaches its required saving; keep the current booking.");
            }
            Confidence confidence = decision == Decision.NEEDS_REVIEW ? Confidence.LOW
                    : nearMiss ? Confidence.MEDIUM : Confidence.HIGH;
            return new Recommendation(booking.pnr(), decision, null, null, confidence, flags, reasons, rejected,
                    null, feeUsed, false, List.of("Decision is " + decision), capturedAt);
        }

        List<String> autoReasons = autoIneligibleReasons(booking, chosen, decision);
        return new Recommendation(booking.pnr(), decision, chosen.offer().offerId(), breakdown(chosen),
                confidence(decision, chosen), chosen.flags(), reasons(booking, chosen, decision), rejected,
                chosen.fx(), feeUsed, autoReasons.isEmpty(), autoReasons, capturedAt);
    }

    private SavingsBreakdown breakdown(Evaluated e) {
        return new SavingsBreakdown(e.savings().gross(), e.savings().changeFeeTotal(), e.savings().net(),
                e.base(), e.items(), e.required(), e.margin());
    }

    private Confidence confidence(Decision decision, Evaluated chosen) {
        if (decision == Decision.NEEDS_REVIEW) {
            return Confidence.MEDIUM;
        }
        if (chosen.margin().compareTo(chosen.base()) < 0) {
            return Confidence.LOW;
        }
        boolean untouched = chosen.items().isEmpty() && chosen.flags().isEmpty() && chosen.fx() == null;
        return untouched ? Confidence.HIGH : Confidence.MEDIUM;
    }

    private List<String> reasons(Booking booking, Evaluated e, Decision decision) {
        List<String> reasons = new ArrayList<>();
        Money paid = booking.ticket().pricePerPassenger();
        reasons.add("Offer " + e.offer().offerId() + " (" + e.offer().segment().flightNumber() + ") costs "
                + e.price() + " per passenger against " + paid + " booked; gross saving " + e.savings().gross()
                + ", change fee " + e.savings().changeFeeTotal() + " (existing ticket), net saving " + e.savings().net() + ".");
        if (e.fx() != null) {
            reasons.add("The offer price " + e.offer().pricePerPassenger() + " was converted at " + e.fx().rate().toPlainString()
                    + " (" + e.fx().source() + "); the converted figure is an estimate.");
        }
        reasons.add("Required saving " + e.required() + " = base threshold " + e.base() + " ("
                + config.baseThresholdPercent().stripTrailingZeros().toPlainString() + "% of the fare paid) + inconveniences "
                + e.penalty() + "; margin " + e.margin() + ".");
        for (InconvenienceItem item : e.items()) {
            reasons.add("Inconvenience: " + item.description() + " adds " + item.percentOfFare().toPlainString()
                    + "% of the fare (" + item.amount() + ").");
        }
        if (decision == Decision.NEEDS_REVIEW) {
            reasons.add("The offer is profitable but worsens the fare conditions ("
                    + e.flags().stream().filter(RiskFlag::isBlocking).map(Enum::name).collect(Collectors.joining(", "))
                    + "), so a human must decide.");
        }
        return reasons;
    }

    private String rejectionReason(Evaluated e, Evaluated chosen) {
        if (!e.qualifies()) {
            return "Net saving " + e.savings().net() + " is below the required " + e.required()
                    + " (base " + e.base() + " + inconveniences " + e.penalty() + ")";
        }
        if (e.blocking() && chosen != null && !chosen.blocking()) {
            return "Qualifies, but worsens the fare conditions ("
                    + e.flags().stream().filter(RiskFlag::isBlocking).map(Enum::name).collect(Collectors.joining(", "))
                    + ") and " + chosen.offer().offerId() + " does not";
        }
        return "Qualifies, but " + (chosen == null ? "no offer" : chosen.offer().offerId()) + " has a better margin";
    }

    /** Conditions under which a rebooking could be performed without a human; empty means eligible. */
    private List<String> autoIneligibleReasons(Booking booking, Evaluated e, Decision decision) {
        List<String> why = new ArrayList<>();
        if (decision != Decision.REBOOK) {
            why.add("Decision is " + decision);
            return why;
        }
        FlightSegment booked = booking.itinerary().get(0);
        FlightSegment offered = e.offer().segment();
        if (!booked.flightNumber().equals(offered.flightNumber()) || !booked.departure().equals(offered.departure())
                || !booked.arrival().equals(offered.arrival()) || booked.stops() != offered.stops()) {
            why.add("Different flight, times or stops");
        }
        if (booked.cabin() != offered.cabin()) {
            why.add("Different cabin");
        }
        if (!booked.fareBasis().equals(offered.fareBasis())) {
            why.add("Different fare basis");
        }
        if (!e.items().isEmpty()) {
            why.add("Inconveniences present");
        }
        if (!e.flags().isEmpty()) {
            why.add("Fare condition flags: " + e.flags().stream().map(Enum::name).collect(Collectors.joining(", ")));
        }
        if (e.fx() != null) {
            why.add("The price needs a currency conversion, so the saving is only an estimate");
        }
        if (booking.ticket().totalPaid().amount().compareTo(config.autoRebookMaxTotalPaid()) > 0) {
            why.add("The fare paid is above the automatic limit of " + config.autoRebookMaxTotalPaid().toPlainString());
        }
        return why;
    }
}
