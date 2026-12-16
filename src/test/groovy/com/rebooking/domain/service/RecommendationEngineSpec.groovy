package com.rebooking.domain.service

import com.rebooking.adapter.outbound.fx.ConfigFxRateAdapter
import com.rebooking.domain.model.*
import spock.lang.Specification

import java.time.Instant

import static com.rebooking.Fixtures.*

class RecommendationEngineSpec extends Specification {

    def engine = new RecommendationEngine(PolicyConfig.defaults(), ConfigFxRateAdapter.stub())

    // ---- the five bookings from the fixtures ----

    def "QX7T2A: the same flight and fare for less is rebooked and can be automated"() {
        when:
        def r = engine.recommend(qx7t2a(), feed())

        then:
        r.decision() == Decision.REBOOK
        r.chosenOfferId() == 'OF-1001'
        r.savings().grossSaving() == m('180.00')
        r.savings().changeFeeTotal() == m('100.00')
        r.savings().netSaving() == m('80.00')
        r.savings().baseThreshold() == m('24.00')
        r.savings().requiredSaving() == m('24.00')
        r.savings().margin() == m('56.00')
        r.confidence() == Confidence.HIGH
        r.riskFlags().isEmpty()
        r.autoEligible()
        r.autoIneligibleReasons().isEmpty()
        r.feeUsed().source() == 'EXISTING_TICKET'
        r.feeUsed().total() == m('100.00')
        r.fxUsed() == null
        r.fareFeedCapturedAt() == Instant.parse('2026-07-08T09:00:00Z')
    }

    def "LM9P4C: a cheaper basic economy flight loses once the change fee for two passengers is paid"() {
        when:
        def r = engine.recommend(lm9p4c(), feed())

        then:
        r.decision() == Decision.DO_NOT_REBOOK
        r.chosenOfferId() == null
        r.confidence() == Confidence.HIGH
        r.rejectedOffers()*.offerId() == ['OF-2001']
        r.rejectedOffers()[0].reason().contains('Net saving -90.00 USD is below the required 42.00 USD')
        !r.autoEligible()
    }

    def "RT5K8B: a USD offer is converted into the EUR the traveler paid and reported with its rate"() {
        when:
        def r = engine.recommend(rt5k8b(), feed())

        then:
        r.decision() == Decision.REBOOK
        r.chosenOfferId() == 'OF-3001'
        r.savings().netSaving() == m('255.56', 'EUR')
        r.savings().requiredSaving() == m('110.00', 'EUR')
        r.fxUsed().rate() == new BigDecimal('0.9259259259')
        r.fxUsed().source() == 'STUB'
        r.confidence() == Confidence.MEDIUM
        !r.autoEligible()
        r.autoIneligibleReasons().any { it.contains('currency conversion') }
    }

    def "ZC3N1D: a profitable offer that loses refundability goes to a human"() {
        when:
        def r = engine.recommend(zc3n1d(), feed())

        then:
        r.decision() == Decision.NEEDS_REVIEW
        r.chosenOfferId() == 'OF-4001'
        r.savings().netSaving() == m('140.00')
        r.savings().requiredSaving() == m('32.00')
        r.riskFlags() == [RiskFlag.REFUNDABILITY_LOSS]
        r.confidence() == Confidence.MEDIUM
        !r.autoEligible()
        r.reasons().any { it.contains('REFUNDABILITY_LOSS') }
    }

    def "HB6W9E: neither offer is worth it, one for money and one for a hard limit"() {
        when:
        def r = engine.recommend(hb6w9e(), feed())

        then:
        r.decision() == Decision.DO_NOT_REBOOK
        r.rejectedOffers()*.offerId() == ['OF-5001', 'OF-5002']
        r.rejectedOffers()[0].reason().contains('Net saving -90.00 USD is below the required 13.00 USD')
        r.rejectedOffers()[1].reason().startsWith('Hard limit')
    }

    // ---- thresholds and confidence ----

    def "a thin margin lowers the confidence of a rebooking"() {
        given:
        def thin = new FareFeed(Instant.now(), [offerAt(of1001(), price)])

        when:
        def r = engine.recommend(qx7t2a(), thin)

        then:
        r.decision() == decision
        r.confidence() == confidence

        where:
        price    | decision               | confidence
        '300.00' | Decision.REBOOK        | Confidence.HIGH
        '335.00' | Decision.REBOOK        | Confidence.LOW
        '350.00' | Decision.REBOOK        | Confidence.LOW
        '360.00' | Decision.DO_NOT_REBOOK | Confidence.MEDIUM
    }

    def "a saving that is positive but below the threshold is not rebooked"() {
        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), [offerAt(of1001(), '360.00')]))

        then:
        r.decision() == Decision.DO_NOT_REBOOK
        r.rejectedOffers()[0].reason().contains('below the required 24.00 USD')
    }

    def "inconveniences raise the required saving and are listed in the result"() {
        given:
        def later = variant(of1001(), [depShift: 150, arrShift: 150])

        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), [later]))

        then:
        r.decision() == Decision.REBOOK
        r.savings().requiredSaving() == m('54.00')
        r.savings().inconveniences()*.type() == ['LATER_DEPARTURE', 'LATER_ARRIVAL']
        r.confidence() == Confidence.MEDIUM
        !r.autoEligible()
        r.reasons().any { it.startsWith('Inconvenience: Departs 2 h 30 min later') }
    }

    // ---- choosing between offers ----

    def "prefers a clean offer over a blocked one even when the blocked one saves more"() {
        given:
        def clean = new FareOffer('OF-CLEAN', of1001().segment(), m('335.00'), false, m('100.00'), 1, 5)
        def cheapNoBag = new FareOffer('OF-NOBAG', of1001().segment(), m('200.00'), false, m('100.00'), 0, 5)

        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), [cheapNoBag, clean]))

        then:
        r.decision() == Decision.REBOOK
        r.chosenOfferId() == 'OF-CLEAN'
        r.rejectedOffers()[0].reason().contains('worsens the fare conditions (BAGGAGE_LOSS)')
    }

    def "picks the offer with the largest margin and breaks ties by offer id"() {
        given:
        def a = new FareOffer('OF-B', of1001().segment(), m('280.00'), false, m('100.00'), 1, 5)
        def b = new FareOffer('OF-A', of1001().segment(), m('280.00'), false, m('100.00'), 1, 5)
        def worse = new FareOffer('OF-C', of1001().segment(), m('300.00'), false, m('100.00'), 1, 5)

        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), [a, worse, b]))

        then:
        r.chosenOfferId() == 'OF-A'
        r.rejectedOffers()*.offerId() == ['OF-B', 'OF-C']
    }

    // ---- missing data and unsupported input ----

    def "without an exchange rate the cross-currency offer cannot be compared and goes to review"() {
        given:
        def noRates = new RecommendationEngine(PolicyConfig.defaults(), new ConfigFxRateAdapter([:], 'NONE'))

        when:
        def r = noRates.recommend(rt5k8b(), feed())

        then:
        r.decision() == Decision.NEEDS_REVIEW
        r.chosenOfferId() == null
        r.riskFlags() == [RiskFlag.MISSING_FX_RATE]
        r.confidence() == Confidence.LOW
        r.rejectedOffers()[0].reason().contains('No exchange rate USD to EUR')
    }

    def "a multi-segment booking is routed to review"() {
        given:
        def twoLegs = new Booking('XX1111', 1, qx7t2a().itinerary() + qx7t2a().itinerary(), qx7t2a().ticket())

        when:
        def r = engine.recommend(twoLegs, feed())

        then:
        r.decision() == Decision.NEEDS_REVIEW
        r.riskFlags() == [RiskFlag.UNSUPPORTED_ITINERARY]
        r.confidence() == Confidence.LOW
    }

    def "no offers at all means keep the booking, with high confidence"() {
        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), []))

        then:
        r.decision() == Decision.DO_NOT_REBOOK
        r.confidence() == Confidence.HIGH
        r.reasons()[0].contains('No offers are available')
    }

    // ---- automation eligibility ----

    def "an expensive ticket is never automatic, even when nothing else changes"() {
        given:
        def pricey = new Ticket(m('6000.00'), m('6000.00'), Cabin.ECONOMY, false, m('100.00'), 1)
        def booking = new Booking('BIG', 1, qx7t2a().itinerary(), pricey)

        when:
        def r = engine.recommend(booking, feed())

        then:
        r.decision() == Decision.REBOOK
        !r.autoEligible()
        r.autoIneligibleReasons().any { it.contains('above the automatic limit') }
    }

    def "a different fare basis is not automatic"() {
        given:
        def other = new FareOffer('OF-OTHER', seg('JFK', 'LAX', '2026-08-15T08:00:00', '2026-08-15T11:20:00', 'AA', 'AA118',
                0, Cabin.ECONOMY, 'DIFFERENT'), m('300.00'), false, m('100.00'), 1, 5)

        when:
        def r = engine.recommend(qx7t2a(), new FareFeed(Instant.now(), [other]))

        then:
        r.decision() == Decision.REBOOK
        r.autoIneligibleReasons() == ['Different fare basis']
    }

    private static FareOffer offerAt(FareOffer o, String price) {
        new FareOffer(o.offerId(), o.segment(), m(price), o.refundable(), o.changeFeePerPassenger(),
                o.baggageIncludedPieces(), o.seatsAvailable())
    }
}
