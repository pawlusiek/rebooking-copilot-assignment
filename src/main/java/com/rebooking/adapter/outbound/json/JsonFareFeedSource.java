package com.rebooking.adapter.outbound.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.rebooking.application.port.outbound.FareFeedSource;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.FareOffer;

import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Reads the fare snapshot from a {@code fares_feed.json} file. A malformed offer is skipped with a warning. */
public final class JsonFareFeedSource implements FareFeedSource {

    private static final System.Logger LOG = System.getLogger(JsonFareFeedSource.class.getName());

    private final Path file;

    public JsonFareFeedSource(Path file) {
        this.file = file;
    }

    @Override
    public FareFeed load() {
        List<FareOffer> offers = new ArrayList<>();
        JsonNode[] capturedAtNode = {null};
        int[] index = {0};
        boolean found = JsonSupport.readTopLevel(file, "offers", node -> {
            try {
                offers.add(parseOffer(node));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Skipping offer #" + index[0] + ": " + e.getMessage());
            }
            index[0]++;
        }, (name, value) -> {
            if (name.equals("capturedAt")) {
                capturedAtNode[0] = value;
            }
        });
        if (!found) {
            throw new IllegalArgumentException(file + ": expected an 'offers' array");
        }
        if (capturedAtNode[0] == null || !capturedAtNode[0].isTextual()) {
            throw new IllegalArgumentException(file + ": missing 'capturedAt' timestamp");
        }
        try {
            return new FareFeed(Instant.parse(capturedAtNode[0].asText()), offers);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(file + ": 'capturedAt' is not a valid timestamp");
        }
    }

    static FareOffer parseOffer(JsonNode node) {
        JsonNode route = JsonSupport.field(node, "route");
        return new FareOffer(
                JsonSupport.text(node, "offerId"),
                JsonSupport.segment(node, JsonSupport.text(route, "origin"), JsonSupport.text(route, "destination")),
                JsonSupport.money(node, "price"),
                JsonSupport.bool(node, "refundable"),
                JsonSupport.money(node, "changeFeePerPassenger"),
                JsonSupport.integer(node, "baggageIncludedPieces"),
                JsonSupport.integer(node, "seatsAvailable"));
    }
}
