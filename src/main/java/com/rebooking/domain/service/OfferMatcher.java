package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.FareOffer;
import com.rebooking.domain.model.FlightSegment;
import com.rebooking.domain.model.Recommendation.RejectedOffer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the offers that compete with a booking: same origin, destination and departure date,
 * with enough seats for every passenger. Only single-segment bookings are supported; anything
 * else is reported as unsupported so the caller can route it to review.
 *
 * <p>Offers are indexed by route and date once per fare snapshot, so reviewing a large book of
 * bookings against a large feed does not rescan the whole feed for every booking.
 */
public final class OfferMatcher {

    /** Offers worth evaluating, offers dropped with a reason, and whether the booking is unsupported. */
    public record MatchResult(List<FareOffer> candidates, List<RejectedOffer> rejected, boolean unsupportedItinerary) {
        public MatchResult {
            candidates = List.copyOf(candidates);
            rejected = List.copyOf(rejected);
        }
    }

    private record Indexed(FareFeed feed, Map<String, List<FareOffer>> byRouteAndDate) {
    }

    private volatile Indexed index;

    public MatchResult match(Booking booking, FareFeed feed) {
        if (!booking.isSingleSegment()) {
            return new MatchResult(List.of(), List.of(), true);
        }
        FlightSegment booked = booking.itinerary().get(0);
        List<FareOffer> candidates = new ArrayList<>();
        List<RejectedOffer> rejected = new ArrayList<>();
        for (FareOffer offer : indexFor(feed).getOrDefault(key(booked), List.of())) {
            if (offer.seatsAvailable() < booking.passengers()) {
                rejected.add(new RejectedOffer(offer.offerId(),
                        "Not enough seats: " + offer.seatsAvailable() + " available, " + booking.passengers() + " needed"));
            } else {
                candidates.add(offer);
            }
        }
        return new MatchResult(candidates, rejected, false);
    }

    private Map<String, List<FareOffer>> indexFor(FareFeed feed) {
        Indexed current = index;
        if (current != null && current.feed() == feed) {
            return current.byRouteAndDate();
        }
        Map<String, List<FareOffer>> byKey = new HashMap<>();
        for (FareOffer offer : feed.offers()) {
            byKey.computeIfAbsent(key(offer.segment()), k -> new ArrayList<>()).add(offer);
        }
        index = new Indexed(feed, byKey);
        return byKey;
    }

    private static String key(FlightSegment s) {
        return s.origin() + '|' + s.destination() + '|' + s.departureDate();
    }
}
