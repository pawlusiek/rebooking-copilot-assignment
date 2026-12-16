package com.rebooking.domain.model

import spock.lang.Specification

import java.time.Instant
import java.time.LocalDateTime

class ModelValidationSpec extends Specification {

    static FlightSegment segment(Map overrides = [:]) {
        def v = [origin: 'JFK', destination: 'LAX', departure: LocalDateTime.parse('2026-08-15T08:00:00'),
                 arrival: LocalDateTime.parse('2026-08-15T11:20:00'), carrier: 'AA', flightNumber: 'AA118',
                 stops: 0, cabin: Cabin.ECONOMY, fareBasis: 'QAA7ZNR'] + overrides
        new FlightSegment(v.origin, v.destination, v.departure, v.arrival, v.carrier, v.flightNumber,
                v.stops, v.cabin, v.fareBasis)
    }

    static Ticket ticket(Map overrides = [:]) {
        def v = [price: Money.of('480', 'USD'), total: Money.of('480', 'USD'), cabin: Cabin.ECONOMY,
                 refundable: false, fee: Money.of('100', 'USD'), bags: 1] + overrides
        new Ticket(v.price, v.total, v.cabin, v.refundable, v.fee, v.bags)
    }

    def "a valid single-segment booking exposes its currency and shape"() {
        when:
        def booking = new Booking('QX7T2A', 1, [segment()], ticket())

        then:
        booking.isSingleSegment()
        booking.currency() == Currency.getInstance('USD')
        booking.itinerary().size() == 1
    }

    def "a booking needs at least one passenger and one segment"() {
        when:
        new Booking('QX7T2A', passengers, itinerary, ticket())

        then:
        thrown(IllegalArgumentException)

        where:
        passengers | itinerary
        0          | [segment()]
        -1         | [segment()]
        1          | []
    }

    def "a booking with several segments is not single-segment"() {
        expect:
        !new Booking('XX', 1, [segment(), segment(origin: 'LAX', destination: 'JFK')], ticket()).isSingleSegment()
    }

    def "a segment rejects blank text and negative stops"() {
        when:
        segment(overrides)

        then:
        thrown(IllegalArgumentException)

        where:
        overrides << [[origin: ' '], [flightNumber: ''], [stops: -1], [fareBasis: null]]
    }

    def "a ticket rejects negative prices and mixed currencies"() {
        when:
        ticket(overrides)

        then:
        thrown(IllegalArgumentException)

        where:
        overrides << [[price: Money.of('-1', 'USD')],
                      [fee: Money.of('10', 'EUR')],
                      [bags: -1]]
    }

    def "an offer rejects negative seats, baggage and prices"() {
        when:
        new FareOffer('OF-1', segment(), price, false, Money.of('0', 'USD'), bags, seats)

        then:
        thrown(IllegalArgumentException)

        where:
        price               | bags | seats
        Money.of('-5', 'USD') | 1    | 1
        Money.of('5', 'USD')  | -1   | 1
        Money.of('5', 'USD')  | 1    | -1
    }

    def "a fare feed keeps its snapshot time and defensively copies its offers"() {
        given:
        def offers = [new FareOffer('OF-1', segment(), Money.of('300', 'USD'), false, Money.of('100', 'USD'), 1, 5)]
        def feed = new FareFeed(Instant.parse('2026-07-08T09:00:00Z'), offers)

        when:
        offers.clear()

        then:
        feed.offers().size() == 1
        feed.capturedAt() == Instant.parse('2026-07-08T09:00:00Z')
    }

    def "cabins are ranked from basic economy up"() {
        expect:
        Cabin.BASIC_ECONOMY.isLowerThan(Cabin.ECONOMY)
        Cabin.ECONOMY.isLowerThan(Cabin.BUSINESS)
        !Cabin.BUSINESS.isLowerThan(Cabin.ECONOMY)
        !Cabin.ECONOMY.isLowerThan(Cabin.ECONOMY)
    }

    def "only the condition-worsening flags block an automatic rebooking"() {
        expect:
        RiskFlag.CABIN_DOWNGRADE.blocking
        RiskFlag.BAGGAGE_LOSS.blocking
        RiskFlag.REFUNDABILITY_LOSS.blocking
        !RiskFlag.HIGHER_CHANGE_FEE.blocking
    }
}
