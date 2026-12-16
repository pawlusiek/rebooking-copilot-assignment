package com.rebooking.domain.model;

/** Cabin classes ordered from lowest to highest; the declaration order is the ranking. */
public enum Cabin {
    BASIC_ECONOMY,
    ECONOMY,
    PREMIUM_ECONOMY,
    BUSINESS,
    FIRST;

    public boolean isLowerThan(Cabin other) {
        return ordinal() < other.ordinal();
    }
}
