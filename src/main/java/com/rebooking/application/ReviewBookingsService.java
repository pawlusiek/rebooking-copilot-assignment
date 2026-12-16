package com.rebooking.application;

import com.rebooking.application.port.inbound.ReviewBookingsUseCase;
import com.rebooking.application.port.outbound.BookingSource;
import com.rebooking.application.port.outbound.FareFeedSource;
import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.Confidence;
import com.rebooking.domain.model.Decision;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.Recommendation;
import com.rebooking.domain.service.Recommender;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Loads bookings and the fare snapshot, and asks the domain for one recommendation per booking.
 * A failure on one booking becomes a NEEDS_REVIEW result for that booking only.
 */
public final class ReviewBookingsService implements ReviewBookingsUseCase {

    private static final System.Logger LOG = System.getLogger(ReviewBookingsService.class.getName());

    private final BookingSource bookings;
    private final FareFeedSource fares;
    private final Recommender recommender;

    public ReviewBookingsService(BookingSource bookings, FareFeedSource fares, Recommender recommender) {
        this.bookings = bookings;
        this.fares = fares;
        this.recommender = recommender;
    }

    @Override
    public List<Recommendation> reviewAll() {
        List<Booking> all = bookings.load();
        FareFeed feed = fares.load();
        List<Recommendation> results = new ArrayList<>();
        for (Booking booking : all) {
            results.add(safely(booking, feed));
        }
        return results;
    }

    @Override
    public Recommendation review(Booking booking) {
        return safely(booking, fares.load());
    }

    @Override
    public Optional<Recommendation> reviewByPnr(String pnr) {
        return bookings.load().stream()
                .filter(b -> b.pnr().equalsIgnoreCase(pnr))
                .findFirst()
                .map(this::review);
    }

    private Recommendation safely(Booking booking, FareFeed feed) {
        try {
            return recommender.recommend(booking, feed);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Review of " + booking.pnr() + " failed: " + e);
            return new Recommendation(booking.pnr(), Decision.NEEDS_REVIEW, null, null, Confidence.LOW, List.of(),
                    List.of("The automatic review failed (" + e.getClass().getSimpleName() + "), so a human must review this booking."),
                    List.of(), null, null, false, List.of("Decision is NEEDS_REVIEW"), feed.capturedAt());
        }
    }
}
