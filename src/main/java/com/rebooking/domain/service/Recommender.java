package com.rebooking.domain.service;

import com.rebooking.domain.model.Booking;
import com.rebooking.domain.model.FareFeed;
import com.rebooking.domain.model.Recommendation;

/** Turns one booking and a fare snapshot into a recommendation. */
public interface Recommender {

    Recommendation recommend(Booking booking, FareFeed feed);
}
