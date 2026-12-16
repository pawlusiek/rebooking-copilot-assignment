package com.rebooking.adapter.outbound.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.rebooking.application.port.outbound.BookingSource;
import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.FlightSegment;
import com.rebooking.domain.model.Ticket;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads bookings from a {@code pnrs.json} file. A malformed booking is skipped with a warning so
 * that one bad record never stops the rest.
 */
public final class JsonBookingSource implements BookingSource {

    private static final System.Logger LOG = System.getLogger(JsonBookingSource.class.getName());

    private final Path file;

    public JsonBookingSource(Path file) {
        this.file = file;
    }

    /** Parses one booking from the JSON shape used by a single {@code pnrs} entry. Also used by the REST adapter. */
    public static Booking parse(JsonNode node) {
        List<FlightSegment> itinerary = new ArrayList<>();
        JsonNode segments = JsonSupport.field(node, "itinerary");
        if (!segments.isArray()) {
            throw new IllegalArgumentException("field 'itinerary' must be an array");
        }
        for (JsonNode s : segments) {
            itinerary.add(JsonSupport.segment(s, JsonSupport.text(s, "origin"), JsonSupport.text(s, "destination")));
        }
        JsonNode t = JsonSupport.field(node, "ticket");
        Ticket ticket = new Ticket(
                JsonSupport.money(t, "pricePerPassenger"),
                JsonSupport.money(t, "totalPaid"),
                JsonSupport.cabin(t, "cabin"),
                JsonSupport.bool(t, "refundable"),
                JsonSupport.money(t, "changeFeePerPassenger"),
                JsonSupport.integer(t, "baggageIncludedPieces"));
        Booking booking = new Booking(JsonSupport.text(node, "pnr"), JsonSupport.integer(node, "passengers"), itinerary, ticket);
        if (ticket.pricePerPassenger().times(booking.passengers()).compareTo(ticket.totalPaid()) != 0) {
            LOG.log(System.Logger.Level.WARNING, "Booking " + booking.pnr()
                    + ": totalPaid " + ticket.totalPaid() + " differs from price per passenger x passengers");
        }
        return booking;
    }

    @Override
    public List<Booking> load() {
        List<Booking> bookings = new ArrayList<>();
        int[] index = {0};
        boolean found = JsonSupport.readTopLevel(file, "pnrs", node -> {
            try {
                bookings.add(parse(node));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Skipping booking #" + index[0] + ": " + e.getMessage());
            }
            index[0]++;
        }, (name, value) -> { });
        if (!found) {
            throw new IllegalArgumentException(file + ": expected a 'pnrs' array");
        }
        return bookings;
    }
}
