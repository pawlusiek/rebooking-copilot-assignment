package com.rebooking.adapter.outbound.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rebooking.domain.model.Cabin;
import com.rebooking.domain.model.FlightSegment;
import com.rebooking.domain.model.Money;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Shared helpers for reading the fixture files. Every missing or malformed field fails with its name. */
final class JsonSupport {

    private JsonSupport() {
    }

    static ObjectMapper mapper() {
        return new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    /**
     * Streams a top-level JSON object: every element of the array called {@code arrayName} is handed
     * to {@code onElement} one at a time (so a huge file is never held in memory as a tree), and every
     * other top-level field to {@code onOtherField}.
     *
     * @return whether the array was present
     */
    static boolean readTopLevel(Path file, String arrayName, Consumer<JsonNode> onElement,
                                BiConsumer<String, JsonNode> onOtherField) {
        ObjectMapper mapper = mapper();
        try (JsonParser parser = mapper.getFactory().createParser(file.toFile())) {
            parser.setCodec(mapper);
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IllegalArgumentException(file + ": expected a JSON object");
            }
            boolean found = false;
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                JsonToken token = parser.nextToken();
                if (name.equals(arrayName)) {
                    if (token != JsonToken.START_ARRAY) {
                        throw new IllegalArgumentException(file + ": expected a '" + arrayName + "' array");
                    }
                    found = true;
                    while (parser.nextToken() != JsonToken.END_ARRAY) {
                        onElement.accept(parser.readValueAsTree());
                    }
                } else {
                    onOtherField.accept(name, parser.readValueAsTree());
                }
            }
            return found;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(file + ": invalid JSON (" + e.getOriginalMessage() + ")", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    static JsonNode field(JsonNode node, String name) {
        JsonNode value = node == null ? null : node.get(name);
        if (value == null || value.isNull()) {
            throw new IllegalArgumentException("missing field '" + name + "'");
        }
        return value;
    }

    static String text(JsonNode node, String name) {
        JsonNode value = field(node, name);
        if (!value.isTextual()) {
            throw new IllegalArgumentException("field '" + name + "' must be text");
        }
        return value.asText();
    }

    static int integer(JsonNode node, String name) {
        JsonNode value = field(node, name);
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException("field '" + name + "' must be an integer");
        }
        return value.asInt();
    }

    static boolean bool(JsonNode node, String name) {
        JsonNode value = field(node, name);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException("field '" + name + "' must be true or false");
        }
        return value.asBoolean();
    }

    static Money money(JsonNode node, String name) {
        JsonNode value = field(node, name);
        JsonNode amount = field(value, "amount");
        if (!amount.isNumber()) {
            throw new IllegalArgumentException("field '" + name + ".amount' must be a number");
        }
        return Money.of(amount.decimalValue(), java.util.Currency.getInstance(text(value, "currency")));
    }

    static Cabin cabin(JsonNode node, String name) {
        String value = text(node, name);
        try {
            return Cabin.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown cabin '" + value + "'");
        }
    }

    static LocalDateTime dateTime(JsonNode node, String name) {
        try {
            return LocalDateTime.parse(text(node, name));
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("field '" + name + "' is not a date-time");
        }
    }

    static FlightSegment segment(JsonNode node, String origin, String destination) {
        return new FlightSegment(origin, destination, dateTime(node, "departure"), dateTime(node, "arrival"),
                text(node, "carrier"), text(node, "flightNumber"), integer(node, "stops"),
                cabin(node, "cabin"), text(node, "fareBasis"));
    }
}
