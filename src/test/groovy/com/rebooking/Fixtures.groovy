package com.rebooking

import com.rebooking.domain.model.*

import java.time.Instant
import java.time.LocalDateTime

/** The five bookings and six offers from fixtures/, built in code so unit tests do not depend on JSON parsing. */
class Fixtures {

    static Money m(String amount, String currency = 'USD') { Money.of(amount, currency) }

    static FlightSegment seg(String o, String d, String dep, String arr, String carrier, String flight,
                             int stops, Cabin cabin, String fareBasis) {
        new FlightSegment(o, d, LocalDateTime.parse(dep), LocalDateTime.parse(arr), carrier, flight, stops, cabin, fareBasis)
    }

    static Booking qx7t2a() {
        new Booking('QX7T2A', 1,
                [seg('JFK', 'LAX', '2026-08-15T08:00:00', '2026-08-15T11:20:00', 'AA', 'AA118', 0, Cabin.ECONOMY, 'QAA7ZNR')],
                new Ticket(m('480.00'), m('480.00'), Cabin.ECONOMY, false, m('100.00'), 1))
    }

    static Booking lm9p4c() {
        new Booking('LM9P4C', 2,
                [seg('SFO', 'ORD', '2026-09-02T13:30:00', '2026-09-02T19:45:00', 'UA', 'UA642', 0, Cabin.ECONOMY, 'KUA14')],
                new Ticket(m('350.00'), m('700.00'), Cabin.ECONOMY, false, m('75.00'), 1))
    }

    static Booking rt5k8b() {
        new Booking('RT5K8B', 1,
                [seg('LHR', 'JFK', '2026-08-20T10:15:00', '2026-08-20T13:10:00', 'BA', 'BA175', 0, Cabin.BUSINESS, 'JBAFLEX')],
                new Ticket(m('2200.00', 'EUR'), m('2200.00', 'EUR'), Cabin.BUSINESS, true, m('0.00', 'EUR'), 2))
    }

    static Booking zc3n1d() {
        new Booking('ZC3N1D', 1,
                [seg('MIA', 'BOG', '2026-10-10T22:05:00', '2026-10-11T01:40:00', 'AV', 'AV24', 0, Cabin.ECONOMY, 'YAVREF')],
                new Ticket(m('640.00'), m('640.00'), Cabin.ECONOMY, true, m('0.00'), 1))
    }

    static Booking hb6w9e() {
        new Booking('HB6W9E', 1,
                [seg('SEA', 'DEN', '2026-08-30T06:45:00', '2026-08-30T10:05:00', 'AS', 'AS612', 0, Cabin.ECONOMY, 'GAS21NR')],
                new Ticket(m('260.00'), m('260.00'), Cabin.ECONOMY, false, m('150.00'), 1))
    }

    static List<Booking> bookings() { [qx7t2a(), lm9p4c(), rt5k8b(), zc3n1d(), hb6w9e()] }

    static FareOffer of1001() {
        new FareOffer('OF-1001', seg('JFK', 'LAX', '2026-08-15T08:00:00', '2026-08-15T11:20:00', 'AA', 'AA118', 0, Cabin.ECONOMY, 'QAA7ZNR'),
                m('300.00'), false, m('100.00'), 1, 5)
    }

    static FareOffer of2001() {
        new FareOffer('OF-2001', seg('SFO', 'ORD', '2026-09-02T13:10:00', '2026-09-02T19:25:00', 'UA', 'UA640', 0, Cabin.BASIC_ECONOMY, 'NUA00BsC'),
                m('320.00'), false, m('75.00'), 0, 9)
    }

    static FareOffer of3001() {
        new FareOffer('OF-3001', seg('LHR', 'JFK', '2026-08-20T10:15:00', '2026-08-20T13:10:00', 'BA', 'BA175', 0, Cabin.BUSINESS, 'JBAFLEX'),
                m('2100.00', 'USD'), true, m('0.00', 'USD'), 2, 2)
    }

    static FareOffer of4001() {
        new FareOffer('OF-4001', seg('MIA', 'BOG', '2026-10-10T22:05:00', '2026-10-11T01:40:00', 'AV', 'AV24', 0, Cabin.ECONOMY, 'OAVNR'),
                m('500.00'), false, m('0.00'), 1, 4)
    }

    static FareOffer of5001() {
        new FareOffer('OF-5001', seg('SEA', 'DEN', '2026-08-30T06:45:00', '2026-08-30T10:05:00', 'AS', 'AS612', 0, Cabin.ECONOMY, 'GAS21NR'),
                m('200.00'), false, m('150.00'), 1, 7)
    }

    static FareOffer of5002() {
        new FareOffer('OF-5002', seg('SEA', 'DEN', '2026-08-30T21:20:00', '2026-08-31T03:55:00', 'F9', 'F9310', 1, Cabin.BASIC_ECONOMY, 'ZZF9BsC'),
                m('150.00'), false, m('0.00'), 0, 1)
    }

    static FareFeed feed() {
        new FareFeed(Instant.parse('2026-07-08T09:00:00Z'), [of1001(), of2001(), of3001(), of4001(), of5001(), of5002()])
    }

    /** A copy of {@code o} with shifted times, a different stop count or carrier. */
    static FareOffer variant(FareOffer o, Map changes) {
        def s = o.segment()
        def segment = new FlightSegment(s.origin(), s.destination(),
                s.departure().plusMinutes((changes.depShift ?: 0) as long),
                s.arrival().plusMinutes((changes.arrShift ?: 0) as long),
                changes.carrier ?: s.carrier(), s.flightNumber(),
                changes.containsKey('stops') ? changes.stops as int : s.stops(), s.cabin(), s.fareBasis())
        new FareOffer(o.offerId(), segment, o.pricePerPassenger(), o.refundable(),
                o.changeFeePerPassenger(), o.baggageIncludedPieces(), o.seatsAvailable())
    }
}
