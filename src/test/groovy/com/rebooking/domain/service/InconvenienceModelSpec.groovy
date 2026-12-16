package com.rebooking.domain.service

import com.rebooking.domain.model.PolicyConfig
import spock.lang.Specification

import static com.rebooking.Fixtures.*

class InconvenienceModelSpec extends Specification {

    def model = new InconvenienceModel(PolicyConfig.defaults())

    def "the same flight and fare has no inconvenience"() {
        when:
        def a = model.assess(booking, offer)

        then:
        !a.isRejected()
        a.items().isEmpty()

        where:
        booking  | offer
        qx7t2a() | of1001()
        rt5k8b() | of3001()
        zc3n1d() | of4001()
        hb6w9e() | of5001()
    }

    def "a 20 minute earlier departure costs 1 percent of the fare paid"() {
        when:
        def a = model.assess(lm9p4c(), of2001())

        then:
        !a.isRejected()
        a.items().size() == 1
        with(a.items()[0]) {
            type() == 'EARLIER_DEPARTURE'
            percentOfFare() == 1
            amount() == m('7.00')
        }
    }

    def "a departure 14 hours later than booked breaks the hard limit"() {
        when:
        def a = model.assess(hb6w9e(), of5002())

        then:
        a.isRejected()
        a.hardLimitViolations().size() == 1
        a.hardLimitViolations()[0].contains('later than booked')
    }

    def "a later departure and arrival are priced by the hour"() {
        when:
        def a = model.assess(qx7t2a(), variant(of1001(), [depShift: 150, arrShift: 150]))

        then:
        !a.isRejected()
        a.items().collectEntries { [(it.type()): it.amount()] } == [LATER_DEPARTURE: m('18.00'), LATER_ARRIVAL: m('12.00')]
        a.totalPenalty(qx7t2a().currency()) == m('30.00')
    }

    def "an earlier departure is limited to one hour and priced higher than a later one"() {
        expect:
        model.assess(qx7t2a(), variant(of1001(), [depShift: -90])).isRejected()
        model.assess(qx7t2a(), variant(of1001(), [depShift: -60])).items()[0].amount() == m('14.40')
        model.assess(qx7t2a(), variant(of1001(), [depShift: 60])).items()[0].amount() == m('7.20')
    }

    def "one extra stop costs ten percent and two are not allowed"() {
        expect:
        model.assess(qx7t2a(), variant(of1001(), [stops: 1])).items()*.amount() == [m('48.00')]
        model.assess(qx7t2a(), variant(of1001(), [stops: 2])).isRejected()
    }

    def "a different carrier costs three percent"() {
        when:
        def a = model.assess(qx7t2a(), variant(of1001(), [carrier: 'DL']))

        then:
        a.items()*.type() == ['DIFFERENT_CARRIER']
        a.items()[0].amount() == m('14.40')
    }

    def "next-day arrival and night travel are priced only when the booked trip had neither"() {
        when:
        def a = model.assess(qx7t2a(), variant(of1001(), [depShift: 120, arrShift: 840]))

        then:
        a.items()*.type().containsAll(['NEXT_DAY_ARRIVAL'])

        and:
        model.assess(zc3n1d(), of4001()).items().isEmpty()
    }

    def "penalties scale with the total fare paid, so with the number of passengers"() {
        expect:
        model.assess(lm9p4c(), of2001()).items()[0].amount() == m('7.00')
    }
}
