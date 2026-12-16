package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.Money;

/**
 * Computes the money side of a rebooking. The change fee is the one on the existing ticket (the
 * fare being changed), per passenger. Everything is in the ticket currency.
 */
public final class SavingsCalculator {

    /** Gross saving, change fee and net saving (gross minus fee). */
    public record Savings(Money gross, Money changeFeeTotal, Money net) {
    }

    /** @param offerPricePerPassenger the offer price already converted into the ticket currency */
    public Savings calculate(Booking booking, Money offerPricePerPassenger) {
        int passengers = booking.passengers();
        Money gross = booking.ticket().pricePerPassenger().minus(offerPricePerPassenger).times(passengers);
        Money fee = booking.ticket().changeFeePerPassenger().times(passengers);
        return new Savings(gross, fee, gross.minus(fee));
    }
}
