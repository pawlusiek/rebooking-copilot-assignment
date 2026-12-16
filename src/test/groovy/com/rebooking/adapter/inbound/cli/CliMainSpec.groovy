package com.rebooking.adapter.inbound.cli

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification

import java.nio.charset.StandardCharsets

class CliMainSpec extends Specification {

    def out = new ByteArrayOutputStream()
    def err = new ByteArrayOutputStream()

    int run(String... args) {
        CliMain.run(args, new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8))
    }

    def "by default only recommendations are in the JSON; kept bookings are explained in the log"() {
        when:
        def code = run('fixtures/pnrs.json', 'fixtures/fares_feed.json')
        def json = new ObjectMapper().readTree(out.toString(StandardCharsets.UTF_8))
        def log = err.toString(StandardCharsets.UTF_8)

        then:
        code == 0
        json*.get('pnr')*.asText() == ['QX7T2A', 'RT5K8B', 'ZC3N1D']
        log.contains('KEEP LM9P4C:')
        log.contains('OF-2001: Net saving -90.00 USD is below the required 42.00 USD')
        log.contains('KEEP HB6W9E:')
        log.contains('OF-5002: Hard limit')
        !log.contains('KEEP QX7T2A')
    }

    def "prints one recommendation per booking as JSON and a summary on stderr with --all"() {
        when:
        def code = run('--all', 'fixtures/pnrs.json', 'fixtures/fares_feed.json')
        def json = new ObjectMapper().readTree(out.toString(StandardCharsets.UTF_8))

        then:
        code == 0
        json.size() == 5
        json*.get('pnr')*.asText() == ['QX7T2A', 'LM9P4C', 'RT5K8B', 'ZC3N1D', 'HB6W9E']
        json*.get('decision')*.asText() == ['REBOOK', 'DO_NOT_REBOOK', 'REBOOK', 'NEEDS_REVIEW', 'DO_NOT_REBOOK']
        err.toString(StandardCharsets.UTF_8).contains('Estimated net saving from REBOOK recommendations: {EUR=255.56, USD=80.00}')
    }

    def "the JSON carries exact amounts, the rate used and the snapshot time"() {
        when:
        run()
        def json = new ObjectMapper().readTree(out.toString(StandardCharsets.UTF_8))
        def qx = json.find { it.get('pnr').asText() == 'QX7T2A' }
        def rt = json.find { it.get('pnr').asText() == 'RT5K8B' }

        then:
        qx.get('chosenOfferId').asText() == 'OF-1001'
        qx.get('autoEligible').asBoolean()
        qx.get('savings').get('netSaving').asText() == '80.00'
        qx.get('savings').get('requiredSaving').asText() == '24.00'
        qx.get('feeUsed').get('total').asText() == '100.00'
        qx.get('fareFeedCapturedAt').asText() == '2026-07-08T09:00:00Z'
        rt.get('savings').get('currency').asText() == 'EUR'
        rt.get('fxUsed').get('source').asText() == 'STUB'
        rt.get('fxUsed').get('rate').asText() == '0.9259259259'
    }

    def "is deterministic: two runs give identical output"() {
        when:
        run()
        def first = out.toString(StandardCharsets.UTF_8)
        out.reset()
        run()

        then:
        first == out.toString(StandardCharsets.UTF_8)
    }

    def "reports wrong usage with exit code 2"() {
        expect:
        run('only-one-argument') == 2
        err.toString(StandardCharsets.UTF_8).contains('Usage')
    }

    def "reports a missing input file with exit code 1"() {
        expect:
        run('fixtures/missing.json', 'fixtures/fares_feed.json') == 1
        err.toString(StandardCharsets.UTF_8).contains('Input error')
    }
}
