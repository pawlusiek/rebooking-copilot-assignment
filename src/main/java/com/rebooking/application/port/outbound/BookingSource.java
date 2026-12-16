package com.rebooking.application.port.outbound;

import com.rebooking.domain.model.Booking;

import java.util.List;

/** Where bookings come from (a JSON file in the prototype, a PNR store in production). */
public interface BookingSource {

    List<Booking> load();
}
