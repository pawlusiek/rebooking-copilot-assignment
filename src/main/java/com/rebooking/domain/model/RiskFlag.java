package com.rebooking.domain.model;

/**
 * Conditions that make an offer worse than, or not comparable to, the booked ticket.
 * A blocking flag never allows an automatic REBOOK, even when the saving is large.
 */
public enum RiskFlag {
    CABIN_DOWNGRADE(true),
    BAGGAGE_LOSS(true),
    REFUNDABILITY_LOSS(true),
    HIGHER_CHANGE_FEE(false),
    UNSUPPORTED_ITINERARY(true),
    MISSING_FX_RATE(true);

    private final boolean blocking;

    RiskFlag(boolean blocking) {
        this.blocking = blocking;
    }

    public boolean isBlocking() {
        return blocking;
    }
}
