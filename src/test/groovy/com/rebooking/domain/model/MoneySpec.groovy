package com.rebooking.domain.model

import spock.lang.Specification

class MoneySpec extends Specification {

    def "adds and subtracts amounts in the same currency"() {
        expect:
        Money.of('100.00', 'USD').plus(Money.of('25.50', 'USD')) == Money.of('125.50', 'USD')
        Money.of('100.00', 'USD').minus(Money.of('130.00', 'USD')) == Money.of('-30.00', 'USD')
    }

    def "refuses arithmetic and comparison across currencies"() {
        when:
        Money.of('10', 'USD').plus(Money.of('10', 'EUR'))

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains('Currency mismatch')

        when:
        Money.of('10', 'USD').compareTo(Money.of('10', 'EUR'))

        then:
        thrown(IllegalArgumentException)
    }

    def "rounds to the currency's fraction digits with HALF_EVEN"() {
        expect:
        Money.of(amount, code).amount().toPlainString() == expected

        where:
        amount  | code  | expected
        '1.005' | 'USD' | '1.00'
        '1.015' | 'USD' | '1.02'
        '2.5'   | 'JPY' | '2'
        '3.5'   | 'JPY' | '4'
        '7'     | 'EUR' | '7.00'
    }

    def "equal amounts are equal regardless of how they were written"() {
        expect:
        Money.of('480', 'USD') == Money.of('480.00', 'USD')
    }

    def "multiplies by a passenger count and by a factor"() {
        expect:
        Money.of('350.00', 'USD').times(2) == Money.of('700.00', 'USD')
        Money.of('100.00', 'USD').times(new BigDecimal('0.925')) == Money.of('92.50', 'USD')
    }

    def "computes percentages of an amount"() {
        expect:
        Money.of('480.00', 'USD').percent(new BigDecimal('5')) == Money.of('24.00', 'USD')
        Money.of('700.00', 'USD').percent(new BigDecimal('1')) == Money.of('7.00', 'USD')
        Money.of('2200.00', 'EUR').percent(new BigDecimal('5')) == Money.of('110.00', 'EUR')
    }

    def "orders amounts and reports sign"() {
        expect:
        Money.of('300', 'USD') < Money.of('480', 'USD')
        Money.of('-90', 'USD').isNegative()
        Money.of('80', 'USD').isPositive()
        !Money.zero(Currency.getInstance('USD')).isPositive()
        !Money.zero(Currency.getInstance('USD')).isNegative()
    }

    def "rejects an unknown currency code and null parts"() {
        when:
        Money.of('10', 'ZZZ')

        then:
        thrown(IllegalArgumentException)

        when:
        new Money(null, Currency.getInstance('USD'))

        then:
        thrown(NullPointerException)
    }
}
