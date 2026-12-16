package com.rebooking.adapter.outbound.fx

import spock.lang.Specification

class ConfigFxRateAdapterSpec extends Specification {

    static Currency c(String code) { Currency.getInstance(code) }

    def fx = ConfigFxRateAdapter.stub()

    def "is labelled as a stub"() {
        expect:
        fx.source() == 'STUB'
    }

    def "returns the configured rate and its inverse"() {
        expect:
        fx.rate(c('EUR'), c('USD')).get() == new BigDecimal('1.08')
        fx.rate(c('USD'), c('EUR')).get() == new BigDecimal('0.9259259259')
    }

    def "the rate between a currency and itself is one"() {
        expect:
        fx.rate(c('USD'), c('USD')).get() == BigDecimal.ONE
    }

    def "an unknown pair is empty, never guessed"() {
        expect:
        fx.rate(c('GBP'), c('USD')).isEmpty()
    }

    def "rejects non-positive rates"() {
        when:
        new ConfigFxRateAdapter(['EUR/USD': rate], 'STUB')

        then:
        thrown(IllegalArgumentException)

        where:
        rate << [BigDecimal.ZERO, new BigDecimal('-1.1')]
    }
}
