package com.rebooking.domain.model;

import java.math.BigDecimal;

/**
 * Tunable decision rules. Percentages are of the total fare paid, so they scale with the value
 * of the ticket and with the number of passengers. Hard limits reject an offer outright,
 * whatever the saving.
 *
 * <p>For the prototype these are fixed defaults; in production they would be per client.
 */
public record PolicyConfig(
        BigDecimal baseThresholdPercent,
        BigDecimal earlierDeparturePercentPerHour,
        BigDecimal laterDeparturePercentPerHour,
        BigDecimal laterArrivalPercentPerHour,
        BigDecimal nextDayArrivalPercent,
        BigDecimal nightTravelPercent,
        BigDecimal extraStopPercent,
        BigDecimal differentCarrierPercent,
        BigDecimal maxEarlierDepartureHours,
        BigDecimal maxLaterDepartureHours,
        int maxExtraStops,
        BigDecimal fxBufferPercent,
        BigDecimal autoRebookMaxTotalPaid) {

    public static PolicyConfig defaults() {
        return new PolicyConfig(
                new BigDecimal("5"),
                new BigDecimal("3"),
                new BigDecimal("1.5"),
                new BigDecimal("1"),
                new BigDecimal("5"),
                new BigDecimal("5"),
                new BigDecimal("10"),
                new BigDecimal("3"),
                new BigDecimal("1"),
                new BigDecimal("4"),
                1,
                BigDecimal.ZERO,
                new BigDecimal("5000"));
    }
}
