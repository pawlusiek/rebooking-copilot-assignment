package com.rebooking.domain.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One flight leg. Times are local to the airport (as in the source data), so differences
 * between two segments of the same route are meaningful, but a segment's own duration is not.
 */
public record FlightSegment(
        String origin,
        String destination,
        LocalDateTime departure,
        LocalDateTime arrival,
        String carrier,
        String flightNumber,
        int stops,
        Cabin cabin,
        String fareBasis) {

    public FlightSegment {
        requireText(origin, "origin");
        requireText(destination, "destination");
        Objects.requireNonNull(departure, "departure");
        Objects.requireNonNull(arrival, "arrival");
        requireText(carrier, "carrier");
        requireText(flightNumber, "flightNumber");
        if (stops < 0) {
            throw new IllegalArgumentException("stops must not be negative: " + stops);
        }
        Objects.requireNonNull(cabin, "cabin");
        requireText(fareBasis, "fareBasis");
    }

    public LocalDate departureDate() {
        return departure.toLocalDate();
    }

    static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
