package com.rebooking.adapter.outbound.fx;

import com.rebooking.application.port.outbound.FxRatePort;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Static exchange rates from configuration. This is a STUB: there is no rate source in the
 * fixtures, and an unknown pair stays unknown instead of being guessed. A rate may be given in
 * one direction; the opposite direction is its inverse.
 */
public final class ConfigFxRateAdapter implements FxRatePort {

    private final Map<String, BigDecimal> rates = new HashMap<>();
    private final String source;

    /** @param rates keys like {@code "EUR/USD"} mean units of USD per one EUR */
    public ConfigFxRateAdapter(Map<String, BigDecimal> rates, String source) {
        Objects.requireNonNull(rates, "rates");
        this.source = Objects.requireNonNull(source, "source");
        rates.forEach((pair, rate) -> {
            if (rate == null || rate.signum() <= 0) {
                throw new IllegalArgumentException("Rate for " + pair + " must be positive");
            }
            this.rates.put(pair, rate);
        });
    }

    /** The prototype's only configured rate: 1 EUR = 1.08 USD, labelled as a stub. */
    public static ConfigFxRateAdapter stub() {
        return new ConfigFxRateAdapter(Map.of("EUR/USD", new BigDecimal("1.08")), "STUB");
    }

    @Override
    public Optional<BigDecimal> rate(Currency from, Currency to) {
        if (from.equals(to)) {
            return Optional.of(BigDecimal.ONE);
        }
        BigDecimal direct = rates.get(key(from, to));
        if (direct != null) {
            return Optional.of(direct);
        }
        BigDecimal inverse = rates.get(key(to, from));
        if (inverse != null) {
            return Optional.of(BigDecimal.ONE.divide(inverse, 10, RoundingMode.HALF_EVEN));
        }
        return Optional.empty();
    }

    @Override
    public String source() {
        return source;
    }

    private static String key(Currency from, Currency to) {
        return from.getCurrencyCode() + "/" + to.getCurrencyCode();
    }
}
