package com.rebooking.domain.service;

import com.rebooking.domain.model.Money;
import com.rebooking.domain.model.Recommendation.FxUsed;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;

/**
 * Converts an offer price into the currency the traveler paid in. A missing rate yields an empty
 * result: the caller must route the case to review instead of guessing.
 */
public final class CurrencyConverter {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final ExchangeRates rates;
    private final BigDecimal adverseBufferPercent;

    /**
     * @param adverseBufferPercent safety margin added to converted costs, so a small rate move
     *                             cannot turn a marginal saving into a loss (0 disables it)
     */
    public CurrencyConverter(ExchangeRates rates, BigDecimal adverseBufferPercent) {
        this.rates = Objects.requireNonNull(rates, "rates");
        this.adverseBufferPercent = Objects.requireNonNull(adverseBufferPercent, "adverseBufferPercent");
    }

    /** The converted amount and, when a conversion happened, the rate used (null otherwise). */
    public record Converted(Money money, FxUsed fxUsed) {
    }

    public Optional<Converted> convert(Money money, Currency target) {
        if (money.currency().equals(target)) {
            return Optional.of(new Converted(money, null));
        }
        return rates.rate(money.currency(), target).map(rate -> {
            BigDecimal buffer = BigDecimal.ONE.add(adverseBufferPercent.divide(HUNDRED, 10, RoundingMode.HALF_EVEN));
            Money converted = money.convertedTo(target, rate.multiply(buffer));
            return new Converted(converted, new FxUsed(money.currency(), target, rate, rates.source()));
        });
    }
}
