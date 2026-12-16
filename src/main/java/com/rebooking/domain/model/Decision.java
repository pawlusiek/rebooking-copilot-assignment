package com.rebooking.domain.model;

public enum Decision {
    /** A better-priced, acceptable fare exists and is worth the effort. */
    REBOOK,
    /** No offer is worth rebooking to. */
    DO_NOT_REBOOK,
    /** A human must decide: missing data, unsupported booking, or worse fare conditions. */
    NEEDS_REVIEW
}
