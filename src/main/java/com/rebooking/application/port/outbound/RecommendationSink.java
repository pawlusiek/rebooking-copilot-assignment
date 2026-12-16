package com.rebooking.application.port.outbound;

import com.rebooking.domain.model.Recommendation;

import java.util.List;

/** Where results go (stdout or a file in the prototype). Delivery to a client is out of scope. */
public interface RecommendationSink {

    void write(List<Recommendation> recommendations);
}
