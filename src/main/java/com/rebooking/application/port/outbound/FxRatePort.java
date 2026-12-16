package com.rebooking.application.port.outbound;

import com.rebooking.domain.service.ExchangeRates;

/**
 * Exchange rates from outside the application (a static stub in the prototype, an FX service in
 * production). A missing rate is a normal outcome and must never be guessed.
 */
public interface FxRatePort extends ExchangeRates {
}
