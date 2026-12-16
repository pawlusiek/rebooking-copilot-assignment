package com.rebooking.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * The agent's structured answer for one booking. Every amount comes from deterministic code
 * and is reproducible from the inputs; nothing here is produced by a language model.
 *
 * <p>{@code chosenOfferId}, {@code savings}, {@code fxUsed} and {@code feeUsed} may be null
 * when there is no chosen offer or no conversion was needed.
 */
public record Recommendation(
        String pnr,
        Decision decision,
        String chosenOfferId,
        SavingsBreakdown savings,
        Confidence confidence,
        List<RiskFlag> riskFlags,
        List<String> reasons,
        List<RejectedOffer> rejectedOffers,
        FxUsed fxUsed,
        FeeUsed feeUsed,
        boolean autoEligible,
        List<String> autoIneligibleReasons,
        Instant fareFeedCapturedAt) {

    public Recommendation {
        FlightSegment.requireText(pnr, "pnr");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(confidence, "confidence");
        riskFlags = List.copyOf(Objects.requireNonNull(riskFlags, "riskFlags"));
        reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        rejectedOffers = List.copyOf(Objects.requireNonNull(rejectedOffers, "rejectedOffers"));
        autoIneligibleReasons = List.copyOf(Objects.requireNonNull(autoIneligibleReasons, "autoIneligibleReasons"));
        Objects.requireNonNull(fareFeedCapturedAt, "fareFeedCapturedAt");
    }

    /** An offer that was considered and discarded, with the reason. */
    public record RejectedOffer(String offerId, String reason) {
    }

    /** The exchange rate used: units of {@code to} per one unit of {@code from}. */
    public record FxUsed(Currency from, Currency to, BigDecimal rate, String source) {
    }

    /** Which change fee priced the exchange, so the choice is visible in the output. */
    public record FeeUsed(String source, Money perPassenger, Money total) {
    }

    /** One inconvenience and the penalty it adds to the required saving. */
    public record InconvenienceItem(String type, String description, BigDecimal percentOfFare, Money amount) {
    }

    /**
     * How the saving was computed. {@code requiredSaving = baseThreshold + sum(inconveniences)},
     * and {@code margin = netSaving - requiredSaving}. All amounts are in the ticket currency.
     */
    public record SavingsBreakdown(
            Money grossSaving,
            Money changeFeeTotal,
            Money netSaving,
            Money baseThreshold,
            List<InconvenienceItem> inconveniences,
            Money requiredSaving,
            Money margin) {

        public SavingsBreakdown {
            Objects.requireNonNull(grossSaving, "grossSaving");
            Objects.requireNonNull(changeFeeTotal, "changeFeeTotal");
            Objects.requireNonNull(netSaving, "netSaving");
            Objects.requireNonNull(baseThreshold, "baseThreshold");
            inconveniences = List.copyOf(Objects.requireNonNull(inconveniences, "inconveniences"));
            Objects.requireNonNull(requiredSaving, "requiredSaving");
            Objects.requireNonNull(margin, "margin");
        }
    }
}
