package com.rebooking.application

import com.rebooking.application.port.outbound.BookingSource
import com.rebooking.application.port.outbound.FareFeedSource
import com.rebooking.domain.model.*
import com.rebooking.domain.service.Recommender
import spock.lang.Specification

import static com.rebooking.Fixtures.*

class ReviewBookingsServiceSpec extends Specification {

    def bookingSource = { bookings() } as BookingSource
    def fareSource = { feed() } as FareFeedSource

    def "returns one recommendation per booking, in order"() {
        given:
        def recommender = { Booking b, FareFeed f -> stub(b, f, Decision.DO_NOT_REBOOK) } as Recommender
        def service = new ReviewBookingsService(bookingSource, fareSource, recommender)

        when:
        def results = service.reviewAll()

        then:
        results*.pnr() == ['QX7T2A', 'LM9P4C', 'RT5K8B', 'ZC3N1D', 'HB6W9E']
    }

    def "a failure on one booking turns into a review for that booking only"() {
        given:
        def recommender = { Booking b, FareFeed f ->
            if (b.pnr() == 'RT5K8B') {
                throw new IllegalStateException('boom')
            }
            stub(b, f, Decision.REBOOK)
        } as Recommender
        def service = new ReviewBookingsService(bookingSource, fareSource, recommender)

        when:
        def results = service.reviewAll()

        then:
        results.size() == 5
        results.find { it.pnr() == 'RT5K8B' }.decision() == Decision.NEEDS_REVIEW
        results.find { it.pnr() == 'RT5K8B' }.confidence() == Confidence.LOW
        results.find { it.pnr() == 'RT5K8B' }.reasons()[0].contains('IllegalStateException')
        results.findAll { it.pnr() != 'RT5K8B' }.every { it.decision() == Decision.REBOOK }
    }

    def "reviews a single booking against the current feed"() {
        given:
        def recommender = { Booking b, FareFeed f -> stub(b, f, Decision.REBOOK) } as Recommender
        def service = new ReviewBookingsService(bookingSource, fareSource, recommender)

        expect:
        service.review(qx7t2a()).pnr() == 'QX7T2A'
    }

    def "a failure to load the fare feed is not swallowed"() {
        given:
        def failing = { throw new UncheckedIOException(new IOException('no feed')) } as FareFeedSource
        def service = new ReviewBookingsService(bookingSource, failing, { b, f -> null } as Recommender)

        when:
        service.reviewAll()

        then:
        thrown(UncheckedIOException)
    }

    private static Recommendation stub(Booking b, FareFeed f, Decision d) {
        new Recommendation(b.pnr(), d, null, null, Confidence.HIGH, [], ['stub'], [], null, null, false, [], f.capturedAt())
    }
}
