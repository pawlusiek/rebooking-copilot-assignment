package com.rebooking.domain.service

import spock.lang.Specification

import static com.rebooking.Fixtures.*

class SavingsCalculatorSpec extends Specification {

    def calculator = new SavingsCalculator()

    def "computes gross saving, change fee and net saving for the fixtures"() {
        when:
        def s = calculator.calculate(booking, m(offerPrice, booking.currency().currencyCode))

        then:
        s.gross() == m(gross, booking.currency().currencyCode)
        s.changeFeeTotal() == m(fee, booking.currency().currencyCode)
        s.net() == m(net, booking.currency().currencyCode)

        where:
        booking  | offerPrice | gross    | fee      | net
        qx7t2a() | '300.00'   | '180.00' | '100.00' | '80.00'
        lm9p4c() | '320.00'   | '60.00'  | '150.00' | '-90.00'
        zc3n1d() | '500.00'   | '140.00' | '0.00'   | '140.00'
        hb6w9e() | '200.00'   | '60.00'  | '150.00' | '-90.00'
        hb6w9e() | '150.00'   | '110.00' | '150.00' | '-40.00'
        rt5k8b() | '1944.44'  | '255.56' | '0.00'   | '255.56'
    }

    def "an offer more expensive than the ticket gives a negative gross saving"() {
        expect:
        calculator.calculate(qx7t2a(), m('500.00')).gross() == m('-20.00')
    }

    def "refuses an offer price in a different currency than the ticket"() {
        when:
        calculator.calculate(rt5k8b(), m('2100.00', 'USD'))

        then:
        thrown(IllegalArgumentException)
    }
}
