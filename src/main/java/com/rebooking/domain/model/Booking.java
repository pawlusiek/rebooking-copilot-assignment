package com.rebooking.domain.model;

import java.util.List;
import java.util.Objects;

/** An existing ticketed booking (PNR) that we review for cheaper alternatives. */
public record Booking(String pnr, int passengers, List<FlightSegment> itinerary, Ticket ticket) {

    public Booking {
        FlightSegment.requireText(pnr, "pnr");
        if (passengers < 1) {
            throw new IllegalArgumentException("passengers must be at least 1: " + passengers);
        }
        Objects.requireNonNull(itinerary, "itinerary");
        if (itinerary.isEmpty()) {
            throw new IllegalArgumentException("itinerary must not be empty");
        }
        itinerary = List.copyOf(itinerary);
        Objects.requireNonNull(ticket, "ticket");
    }

    /** The currency the traveler paid in; all comparisons and results are expressed in it. */
    public java.util.Currency currency() {
        return ticket.totalPaid().currency();
    }

    public boolean isSingleSegment() {
        return itinerary.size() == 1;
    }
}
