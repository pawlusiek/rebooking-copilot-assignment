package com.rebooking.adapter.outbound.json

import com.fasterxml.jackson.databind.ObjectMapper
import com.rebooking.domain.model.Cabin
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class JsonSourcesSpec extends Specification {

    @TempDir
    Path dir

    def mapper = new ObjectMapper()

    def "reads all five bookings from the real fixture"() {
        when:
        def bookings = new JsonBookingSource(Path.of('fixtures/pnrs.json')).load()

        then:
        bookings*.pnr() == ['QX7T2A', 'LM9P4C', 'RT5K8B', 'ZC3N1D', 'HB6W9E']
        bookings.every { it.isSingleSegment() }
    }

    def "maps money, cabin and fare rules exactly"() {
        when:
        def bookings = new JsonBookingSource(Path.of('fixtures/pnrs.json')).load().collectEntries { [(it.pnr()): it] }

        then:
        with(bookings['LM9P4C']) {
            passengers() == 2
            ticket().pricePerPassenger().toString() == '350.00 USD'
            ticket().totalPaid().toString() == '700.00 USD'
            ticket().changeFeePerPassenger().toString() == '75.00 USD'
            !ticket().refundable()
            itinerary()[0].flightNumber() == 'UA642'
        }
        with(bookings['RT5K8B']) {
            currency().currencyCode == 'EUR'
            ticket().cabin() == Cabin.BUSINESS
            ticket().refundable()
            ticket().baggageIncludedPieces() == 2
        }
    }

    def "reads the fare feed with its snapshot time"() {
        when:
        def feed = new JsonFareFeedSource(Path.of('fixtures/fares_feed.json')).load()

        then:
        feed.capturedAt() == Instant.parse('2026-07-08T09:00:00Z')
        feed.offers()*.offerId() == ['OF-1001', 'OF-2001', 'OF-3001', 'OF-4001', 'OF-5001', 'OF-5002']
        with(feed.offers().find { it.offerId() == 'OF-5002' }) {
            segment().stops() == 1
            segment().cabin() == Cabin.BASIC_ECONOMY
            pricePerPassenger().toString() == '150.00 USD'
            seatsAvailable() == 1
            segment().origin() == 'SEA'
        }
        feed.offers().find { it.offerId() == 'OF-3001' }.pricePerPassenger().currency().currencyCode == 'USD'
    }

    def "skips a malformed booking but keeps the good ones"() {
        given:
        Map root = mapper.readValue(Path.of('fixtures/pnrs.json').toFile(), Map)
        def good = root.pnrs[0]
        def noPassengers = new LinkedHashMap(good); noPassengers.remove('passengers')
        def badCurrency = mapper.readValue(mapper.writeValueAsString(good), Map)
        badCurrency.ticket.pricePerPassenger.currency = 'ZZZ'
        def negativePrice = mapper.readValue(mapper.writeValueAsString(good), Map)
        negativePrice.ticket.pricePerPassenger.amount = -5
        def badCabin = mapper.readValue(mapper.writeValueAsString(good), Map)
        badCabin.itinerary[0].cabin = 'LUXURY'
        def file = dir.resolve('pnrs.json')
        mapper.writeValue(file.toFile(), [pnrs: [good, noPassengers, badCurrency, negativePrice, badCabin]])

        when:
        def bookings = new JsonBookingSource(file).load()

        then:
        bookings*.pnr() == ['QX7T2A']
    }

    def "skips a malformed offer but keeps the good ones"() {
        given:
        Map root = mapper.readValue(Path.of('fixtures/fares_feed.json').toFile(), Map)
        def good = root.offers[0]
        def noSeats = new LinkedHashMap(good); noSeats.remove('seatsAvailable')
        def negativeSeats = new LinkedHashMap(good); negativeSeats.seatsAvailable = -1
        def file = dir.resolve('feed.json')
        mapper.writeValue(file.toFile(), [capturedAt: '2026-07-08T09:00:00Z', offers: [good, noSeats, negativeSeats]])

        when:
        def feed = new JsonFareFeedSource(file).load()

        then:
        feed.offers()*.offerId() == ['OF-1001']
    }

    def "fails clearly on a missing file, a missing array or a bad timestamp"() {
        given:
        def noArray = dir.resolve('noarray.json'); Files.writeString(noArray, '{"other": []}')
        def badTime = dir.resolve('badtime.json'); Files.writeString(badTime, '{"capturedAt": "yesterday", "offers": []}')

        when:
        new JsonBookingSource(dir.resolve('missing.json')).load()

        then:
        thrown(UncheckedIOException)

        when:
        new JsonBookingSource(noArray).load()

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains("'pnrs'")

        when:
        new JsonFareFeedSource(badTime).load()

        then:
        thrown(IllegalArgumentException)
    }
}
