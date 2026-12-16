package com.rebooking.application.port.outbound;

import com.rebooking.domain.model.FareFeed;

/** Where currently available fares come from (a JSON snapshot in the prototype). */
public interface FareFeedSource {

    FareFeed load();
}
