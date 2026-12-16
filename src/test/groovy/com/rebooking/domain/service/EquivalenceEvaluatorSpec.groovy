package com.rebooking.domain.service

import com.rebooking.domain.model.RiskFlag
import spock.lang.Specification

import static com.rebooking.Fixtures.*

class EquivalenceEvaluatorSpec extends Specification {

    def evaluator = new EquivalenceEvaluator()

    def "reports what gets worse for each booking and offer in the fixtures"() {
        expect:
        evaluator.flags(booking, offer) == expected

        where:
        booking  | offer    | expected
        qx7t2a() | of1001() | []
        lm9p4c() | of2001() | [RiskFlag.CABIN_DOWNGRADE, RiskFlag.BAGGAGE_LOSS]
        rt5k8b() | of3001() | []
        zc3n1d() | of4001() | [RiskFlag.REFUNDABILITY_LOSS]
        hb6w9e() | of5001() | []
        hb6w9e() | of5002() | [RiskFlag.CABIN_DOWNGRADE, RiskFlag.BAGGAGE_LOSS]
    }

    def "a higher change fee on the new offer is a non-blocking warning"() {
        given:
        def pricier = new com.rebooking.domain.model.FareOffer('OF-X', of1001().segment(), m('300.00'),
                false, m('150.00'), 1, 5)

        when:
        def flags = evaluator.flags(qx7t2a(), pricier)

        then:
        flags == [RiskFlag.HIGHER_CHANGE_FEE]
        !flags[0].blocking
    }

    def "a better offer produces no flags"() {
        given:
        def better = new com.rebooking.domain.model.FareOffer('OF-Y', of1001().segment(), m('300.00'),
                true, m('0.00'), 2, 5)

        expect:
        evaluator.flags(qx7t2a(), better).isEmpty()
    }
}
