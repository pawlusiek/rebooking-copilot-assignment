package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.FareOffer;
import com.rebooking.domain.model.FlightSegment;
import com.rebooking.domain.model.Money;
import com.rebooking.domain.model.PolicyConfig;
import com.rebooking.domain.model.Recommendation.InconvenienceItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Measures how much worse an offer's trip is for the traveler. Hard limits reject an offer
 * outright; everything else becomes a penalty, expressed as a percentage of the total fare paid.
 * The required saving grows with the penalties, so a bigger change needs a bigger saving.
 */
public final class InconvenienceModel {

    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);
    private static final int NIGHT_BEFORE_HOUR = 6;

    private final PolicyConfig config;

    public InconvenienceModel(PolicyConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /** Hard-limit violations (empty when the offer is allowed) and the priced inconveniences. */
    public record Assessment(List<String> hardLimitViolations, List<InconvenienceItem> items) {
        public Assessment {
            hardLimitViolations = List.copyOf(hardLimitViolations);
            items = List.copyOf(items);
        }

        public boolean isRejected() {
            return !hardLimitViolations.isEmpty();
        }

        public Money totalPenalty(java.util.Currency currency) {
            return items.stream().map(InconvenienceItem::amount).reduce(Money.zero(currency), Money::plus);
        }
    }

    public Assessment assess(Booking booking, FareOffer offer) {
        FlightSegment booked = booking.itinerary().get(0);
        FlightSegment offered = offer.segment();
        Money totalPaid = booking.ticket().totalPaid();

        long departureShiftMinutes = Duration.between(booked.departure(), offered.departure()).toMinutes();
        long arrivalShiftMinutes = Duration.between(booked.arrival(), offered.arrival()).toMinutes();
        int extraStops = offered.stops() - booked.stops();

        List<String> violations = new ArrayList<>();
        if (departureShiftMinutes < 0 && BigDecimal.valueOf(-departureShiftMinutes)
                .compareTo(config.maxEarlierDepartureHours().multiply(SIXTY)) > 0) {
            violations.add("Departs " + describeMinutes(-departureShiftMinutes) + " earlier than booked (limit "
                    + config.maxEarlierDepartureHours().stripTrailingZeros().toPlainString() + " h)");
        }
        if (departureShiftMinutes > 0 && BigDecimal.valueOf(departureShiftMinutes)
                .compareTo(config.maxLaterDepartureHours().multiply(SIXTY)) > 0) {
            violations.add("Departs " + describeMinutes(departureShiftMinutes) + " later than booked (limit "
                    + config.maxLaterDepartureHours().stripTrailingZeros().toPlainString() + " h)");
        }
        if (extraStops > config.maxExtraStops()) {
            violations.add(extraStops + " additional stops (limit " + config.maxExtraStops() + ")");
        }

        List<InconvenienceItem> items = new ArrayList<>();
        if (departureShiftMinutes < 0) {
            addItem(items, totalPaid, "EARLIER_DEPARTURE", "Departs " + describeMinutes(-departureShiftMinutes) + " earlier",
                    perHour(-departureShiftMinutes, config.earlierDeparturePercentPerHour()));
        }
        if (departureShiftMinutes > 0) {
            addItem(items, totalPaid, "LATER_DEPARTURE", "Departs " + describeMinutes(departureShiftMinutes) + " later",
                    perHour(departureShiftMinutes, config.laterDeparturePercentPerHour()));
        }
        if (arrivalShiftMinutes > 0) {
            addItem(items, totalPaid, "LATER_ARRIVAL", "Arrives " + describeMinutes(arrivalShiftMinutes) + " later",
                    perHour(arrivalShiftMinutes, config.laterArrivalPercentPerHour()));
        }
        boolean bookedSameDay = booked.arrival().toLocalDate().equals(booked.departure().toLocalDate());
        boolean offeredNextDay = !offered.arrival().toLocalDate().equals(offered.departure().toLocalDate());
        if (bookedSameDay && offeredNextDay) {
            addItem(items, totalPaid, "NEXT_DAY_ARRIVAL", "Arrives on the following day", config.nextDayArrivalPercent());
        }
        if (isNight(offered) && !isNight(booked)) {
            addItem(items, totalPaid, "NIGHT_TRAVEL", "Departs or arrives at night", config.nightTravelPercent());
        }
        if (extraStops > 0) {
            addItem(items, totalPaid, "EXTRA_STOP", extraStops + " additional stop(s)",
                    config.extraStopPercent().multiply(BigDecimal.valueOf(extraStops)));
        }
        if (!offered.carrier().equals(booked.carrier())) {
            addItem(items, totalPaid, "DIFFERENT_CARRIER", "Different carrier (" + booked.carrier() + " to " + offered.carrier() + ")",
                    config.differentCarrierPercent());
        }
        return new Assessment(violations, items);
    }

    private static boolean isNight(FlightSegment s) {
        return s.departure().getHour() < NIGHT_BEFORE_HOUR || s.arrival().getHour() < NIGHT_BEFORE_HOUR;
    }

    private static BigDecimal perHour(long minutes, BigDecimal percentPerHour) {
        return BigDecimal.valueOf(minutes).multiply(percentPerHour).divide(SIXTY, 6, RoundingMode.HALF_EVEN);
    }

    private static void addItem(List<InconvenienceItem> items, Money totalPaid, String type, String description, BigDecimal percent) {
        if (percent.signum() > 0) {
            items.add(new InconvenienceItem(type, description, percent.stripTrailingZeros(), totalPaid.percent(percent)));
        }
    }

    private static String describeMinutes(long minutes) {
        long h = minutes / 60;
        long m = minutes % 60;
        if (h == 0) {
            return m + " min";
        }
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }
}
