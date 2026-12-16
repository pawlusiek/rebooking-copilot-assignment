package com.rebooking.adapter.outbound.json;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rebooking.adapter.json.RecommendationJson;
import com.rebooking.application.port.outbound.RecommendationSink;
import com.rebooking.domain.model.Recommendation;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * Writes the recommendations as one pretty-printed JSON array, one element at a time, so a very
 * large result is never built as a single in-memory document.
 */
public final class JsonRecommendationSink implements RecommendationSink {

    private final PrintStream out;
    private final boolean pretty;
    private final ObjectMapper mapper = new ObjectMapper();

    /** Compact output (the default for volume). */
    public JsonRecommendationSink(PrintStream out) {
        this(out, false);
    }

    public JsonRecommendationSink(PrintStream out, boolean pretty) {
        this.out = out;
        this.pretty = pretty;
    }

    @Override
    public void write(List<Recommendation> recommendations) {
        try (JsonGenerator generator = mapper.getFactory().createGenerator(out, JsonEncoding.UTF8)) {
            generator.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
            generator.setCodec(mapper);
            if (pretty) {
                generator.useDefaultPrettyPrinter();
            }
            generator.writeStartArray();
            for (Recommendation recommendation : recommendations) {
                generator.writeTree(RecommendationJson.toJson(recommendation));
            }
            generator.writeEndArray();
            generator.flush();
            out.println();
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
