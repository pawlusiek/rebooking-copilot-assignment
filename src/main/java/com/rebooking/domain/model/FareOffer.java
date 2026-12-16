package com.rebooking.domain.model;

import java.util.Objects;

/** A currently available fare for one flight. The price is per passenger and treated as all-in. */
public record FareOffer(
        String offerId,
        FlightSegment segment,
        Money pricePerPassenger,
        boolean refundable,
        Money changeFeePerPassenger,
        int baggageIncludedPieces,
        int seatsAvailable) {

    public FareOffer {
        FlightSegment.requireText(offerId, "offerId");
        Objects.requireNonNull(segment, "segment");
        Objects.requireNonNull(pricePerPassenger, "pricePerPassenger");
        Objects.requireNonNull(changeFeePerPassenger, "changeFeePerPassenger");
        if (pricePerPassenger.isNegative() || changeFeePerPassenger.isNegative()) {
            throw new IllegalArgumentException("Prices and fees must not be negative");
        }
        if (baggageIncludedPieces < 0 || seatsAvailable < 0) {
            throw new IllegalArgumentException("baggageIncludedPieces and seatsAvailable must not be negative");
        }
    }
}
