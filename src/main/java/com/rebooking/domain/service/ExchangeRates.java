package com.rebooking.domain.service;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;

/**
 * Exchange rates as the domain needs them. The application's FxRatePort extends this, so the
 * domain never depends on the application layer.
 */
public interface ExchangeRates {

    /** Units of {@code to} per one unit of {@code from}, or empty when the pair is unknown. */
    Optional<BigDecimal> rate(Currency from, Currency to);

    /** Where the rates come from, shown in the result (e.g. "STUB"). */
    String source();
}
