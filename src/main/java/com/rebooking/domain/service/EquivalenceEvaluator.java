package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.FareOffer;
import com.rebooking.domain.model.RiskFlag;
import com.rebooking.domain.model.Ticket;

import java.util.ArrayList;
import java.util.List;

/**
 * Compares the fare conditions of an offer with the booked ticket and reports what gets worse.
 * Conditions are not priced; a blocking flag sends an otherwise profitable offer to human review.
 */
public final class EquivalenceEvaluator {

    public List<RiskFlag> flags(Booking booking, FareOffer offer) {
        Ticket ticket = booking.ticket();
        List<RiskFlag> flags = new ArrayList<>();
        if (offer.segment().cabin().isLowerThan(ticket.cabin())) {
            flags.add(RiskFlag.CABIN_DOWNGRADE);
        }
        if (offer.baggageIncludedPieces() < ticket.baggageIncludedPieces()) {
            flags.add(RiskFlag.BAGGAGE_LOSS);
        }
        if (ticket.refundable() && !offer.refundable()) {
            flags.add(RiskFlag.REFUNDABILITY_LOSS);
        }
        if (offerChangeFeeIsHigher(ticket, offer)) {
            flags.add(RiskFlag.HIGHER_CHANGE_FEE);
        }
        return flags;
    }

    /**
     * A fee in another currency cannot be compared without a rate, so any positive fee there is
     * treated as higher (a non-blocking warning).
     */
    private static boolean offerChangeFeeIsHigher(Ticket ticket, FareOffer offer) {
        if (offer.changeFeePerPassenger().currency().equals(ticket.changeFeePerPassenger().currency())) {
            return offer.changeFeePerPassenger().compareTo(ticket.changeFeePerPassenger()) > 0;
        }
        return offer.changeFeePerPassenger().isPositive();
    }
}
