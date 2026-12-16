package com.rebooking.domain.service

import com.rebooking.domain.model.Booking
import com.rebooking.domain.model.FareFeed
import spock.lang.Specification

import java.time.Instant

import static com.rebooking.Fixtures.*

class OfferMatcherSpec extends Specification {

    def matcher = new OfferMatcher()

    def "finds the competing offers for each booking in the fixtures"() {
        expect:
        matcher.match(booking, feed()).candidates()*.offerId() == expected

        where:
        booking | expected
        qx7t2a() | ['OF-1001']
        lm9p4c() | ['OF-2001']
        rt5k8b() | ['OF-3001']
        zc3n1d() | ['OF-4001']
        hb6w9e() | ['OF-5001', 'OF-5002']
    }

    def "returns nothing, without error, when no offer matches the route and date"() {
        given:
        def emptyFeed = new FareFeed(Instant.parse('2026-07-08T09:00:00Z'), [])

        when:
        def result = matcher.match(qx7t2a(), emptyFeed)

        then:
        result.candidates().isEmpty()
        result.rejected().isEmpty()
        !result.unsupportedItinerary()
    }

    def "ignores an offer for the same route on another date"() {
        given:
        def otherDay = variant(of1001(), [depShift: 24 * 60, arrShift: 24 * 60])
        def feed = new FareFeed(Instant.parse('2026-07-08T09:00:00Z'), [otherDay])

        expect:
        matcher.match(qx7t2a(), feed).candidates().isEmpty()
    }

    def "rejects an offer without enough seats for the whole party, with the reason"() {
        given:
        def twoPassengers = new Booking('HB6W9E', 2, hb6w9e().itinerary(), hb6w9e().ticket())

        when:
        def result = matcher.match(twoPassengers, feed())

        then:
        result.candidates()*.offerId() == ['OF-5001']
        result.rejected()*.offerId() == ['OF-5002']
        result.rejected()[0].reason().contains('Not enough seats: 1 available, 2 needed')
    }

    def "flags a multi-segment booking as unsupported"() {
        given:
        def twoLegs = new Booking('XX1111', 1, qx7t2a().itinerary() + qx7t2a().itinerary(), qx7t2a().ticket())

        when:
        def result = matcher.match(twoLegs, feed())

        then:
        result.unsupportedItinerary()
        result.candidates().isEmpty()
    }
}
