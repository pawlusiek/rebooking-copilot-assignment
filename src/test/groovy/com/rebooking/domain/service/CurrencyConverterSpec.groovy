package com.rebooking.domain.service

import com.rebooking.adapter.outbound.fx.ConfigFxRateAdapter
import spock.lang.Specification

import static com.rebooking.Fixtures.m

class CurrencyConverterSpec extends Specification {

    static Currency c(String code) { Currency.getInstance(code) }

    def converter = new CurrencyConverter(ConfigFxRateAdapter.stub(), BigDecimal.ZERO)

    def "leaves an amount in the target currency untouched and reports no rate"() {
        when:
        def result = converter.convert(m('300.00', 'USD'), c('USD')).get()

        then:
        result.money() == m('300.00', 'USD')
        result.fxUsed() == null
    }

    def "converts an offer price into the traveler's currency and reports the rate used"() {
        when:
        def result = converter.convert(m('2100.00', 'USD'), c('EUR')).get()

        then:
        result.money() == m('1944.44', 'EUR')
        result.fxUsed().rate() == new BigDecimal('0.9259259259')
        result.fxUsed().source() == 'STUB'
        result.fxUsed().from() == c('USD')
        result.fxUsed().to() == c('EUR')
    }

    def "converts in the configured direction"() {
        expect:
        converter.convert(m('100.00', 'EUR'), c('USD')).get().money() == m('108.00', 'USD')
    }

    def "returns empty when there is no rate for the pair"() {
        expect:
        converter.convert(m('100.00', 'GBP'), c('USD')).isEmpty()
    }

    def "an adverse buffer makes the converted cost higher"() {
        given:
        def buffered = new CurrencyConverter(ConfigFxRateAdapter.stub(), new BigDecimal('2'))

        expect:
        buffered.convert(m('2100.00', 'USD'), c('EUR')).get().money() == m('1983.33', 'EUR')
    }
}
