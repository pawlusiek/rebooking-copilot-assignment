package com.rebooking.application.port.inbound;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.Recommendation;

import java.util.List;
import java.util.Optional;

/** The only way into the application. Driving adapters (CLI, REST) call this. */
public interface ReviewBookingsUseCase {

    /** Reviews every booking from the configured booking source. One failing booking never stops the rest. */
    List<Recommendation> reviewAll();

    /** Reviews a single booking against the current fare feed. */
    Recommendation review(Booking booking);

    /** Reviews the booking with this PNR from the configured booking source, or empty if there is none. */
    Optional<Recommendation> reviewByPnr(String pnr);
}
