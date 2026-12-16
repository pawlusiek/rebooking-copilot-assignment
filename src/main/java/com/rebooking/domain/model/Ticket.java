package com.rebooking.domain.model;

import java.util.Objects;

/** Price paid and fare rules of an existing ticket. Prices are per passenger unless stated. */
public record Ticket(
        Money pricePerPassenger,
        Money totalPaid,
        Cabin cabin,
        boolean refundable,
        Money changeFeePerPassenger,
        int baggageIncludedPieces) {

    public Ticket {
        Objects.requireNonNull(pricePerPassenger, "pricePerPassenger");
        Objects.requireNonNull(totalPaid, "totalPaid");
        Objects.requireNonNull(cabin, "cabin");
        Objects.requireNonNull(changeFeePerPassenger, "changeFeePerPassenger");
        if (pricePerPassenger.isNegative() || totalPaid.isNegative() || changeFeePerPassenger.isNegative()) {
            throw new IllegalArgumentException("Prices and fees must not be negative");
        }
        if (!pricePerPassenger.currency().equals(totalPaid.currency())
                || !pricePerPassenger.currency().equals(changeFeePerPassenger.currency())) {
            throw new IllegalArgumentException("A ticket must be priced in a single currency");
        }
        if (baggageIncludedPieces < 0) {
            throw new IllegalArgumentException("baggageIncludedPieces must not be negative");
        }
    }
}
