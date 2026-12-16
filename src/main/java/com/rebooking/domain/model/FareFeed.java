package com.rebooking.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** A snapshot of available fares. {@code capturedAt} travels into every recommendation. */
public record FareFeed(Instant capturedAt, List<FareOffer> offers) {

    public FareFeed {
        Objects.requireNonNull(capturedAt, "capturedAt");
        Objects.requireNonNull(offers, "offers");
        offers = List.copyOf(offers);
    }
}
