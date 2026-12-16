package com.rebooking.adapter.inbound.rest

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.rebooking.adapter.outbound.fx.ConfigFxRateAdapter
import com.rebooking.adapter.outbound.json.JsonBookingSource
import com.rebooking.adapter.outbound.json.JsonFareFeedSource
import com.rebooking.application.ReviewBookingsService
import com.rebooking.domain.model.PolicyConfig
import com.rebooking.domain.service.RecommendationEngine
import spock.lang.Shared
import spock.lang.Specification

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path

class RecommendationRestServerSpec extends Specification {

    @Shared
    RecommendationRestServer server
    @Shared
    def client = HttpClient.newHttpClient()
    @Shared
    def mapper = new ObjectMapper()
    @Shared
    String pnrsJson = Files.readString(Path.of('fixtures/pnrs.json'))

    def setupSpec() {
        def fares = new JsonFareFeedSource(Path.of('fixtures/fares_feed.json'))
        def snapshot = fares.load()
        def source = { snapshot } as com.rebooking.application.port.outbound.FareFeedSource
        def service = new ReviewBookingsService(new JsonBookingSource(Path.of('fixtures/pnrs.json')), source,
                new RecommendationEngine(PolicyConfig.defaults(), ConfigFxRateAdapter.stub()))
        server = new RecommendationRestServer(0, service, source)
        server.start()
    }

    def cleanupSpec() {
        server.close()
    }

    private HttpResponse<String> call(String method, String path, String body = null) {
        def builder = HttpRequest.newBuilder(URI.create("http://localhost:${server.port()}${path}"))
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
        client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private JsonNode json(HttpResponse<String> response) {
        mapper.readTree(response.body())
    }

    def "health reports the fare snapshot in use"() {
        when:
        def response = call('GET', '/health')

        then:
        response.statusCode() == 200
        json(response).get('status').asText() == 'UP'
        json(response).get('fareFeedCapturedAt').asText() == '2026-07-08T09:00:00Z'
        json(response).get('offers').asInt() == 6
    }

    def "posting the fixture bookings returns only the recommendations"() {
        when:
        def response = call('POST', '/recommendations', pnrsJson)
        def body = json(response)

        then:
        response.statusCode() == 200
        response.headers().firstValue('Content-Type').get().startsWith('application/json')
        body.get('reviewed').asInt() == 5
        body.get('returned').asInt() == 3
        body.get('recommendations')*.get('pnr')*.asText() == ['QX7T2A', 'RT5K8B', 'ZC3N1D']
    }

    def "all=true also returns the bookings we keep, with the reason each offer was dropped"() {
        when:
        def body = json(call('POST', '/recommendations?all=true', pnrsJson))
        def hb = body.get('recommendations').find { it.get('pnr').asText() == 'HB6W9E' }

        then:
        body.get('returned').asInt() == 5
        hb.get('decision').asText() == 'DO_NOT_REBOOK'
        hb.get('rejectedOffers')*.get('offerId')*.asText() == ['OF-5001', 'OF-5002']
    }

    def "a single booking object is accepted"() {
        given:
        def single = mapper.writeValueAsString(mapper.readTree(pnrsJson).get('pnrs').get(0))

        when:
        def body = json(call('POST', '/recommendations', single))

        then:
        body.get('recommendations').size() == 1
        body.get('recommendations').get(0).get('chosenOfferId').asText() == 'OF-1001'
        body.get('recommendations').get(0).get('savings').get('netSaving').asText() == '80.00'
    }

    def "GET reviews the bookings the server started with"() {
        when:
        def body = json(call('GET', '/recommendations'))

        then:
        body.get('returned').asInt() == 3
    }

    def "GET /recommendations/{pnr} returns just that booking's recommendation"() {
        when:
        def response = call('GET', '/recommendations/QX7T2A')
        def body = json(response)

        then:
        response.statusCode() == 200
        body.get('pnr').asText() == 'QX7T2A'
        body.get('decision').asText() == 'REBOOK'
        body.get('chosenOfferId').asText() == 'OF-1001'
        !body.has('recommendations')
    }

    def "GET /recommendations/{pnr} answers for a kept booking too, with the reasons"() {
        when:
        def body = json(call('GET', '/recommendations/HB6W9E'))

        then:
        body.get('decision').asText() == 'DO_NOT_REBOOK'
        body.get('rejectedOffers').size() == 2
    }

    def "an unknown reservation code is a 404, and only GET is allowed on it"() {
        expect:
        call('GET', '/recommendations/NOPE00').statusCode() == 404
        call('POST', '/recommendations/QX7T2A', '{}').statusCode() == 405
    }

    def "bad input is a 400 with an explanation, not a crash"() {
        when:
        def response = call('POST', '/recommendations', payload)

        then:
        response.statusCode() == 400
        json(response).get('error').asText().contains(expected)

        where:
        payload                                | expected
        ''                                     | 'empty'
        '{not json'                            | 'not valid JSON'
        '{"pnrs": {"a": 1}}'                   | "'pnrs' must be an array"
        '42'                                   | 'Expected a booking'
        '{"pnrs": [{"pnr": "X"}]}'             | 'Booking #0 is invalid'
    }

    def "unsupported methods and unknown paths are refused"() {
        expect:
        call('DELETE', '/recommendations').statusCode() == 405
        call('POST', '/health').statusCode() == 405
        call('GET', '/nope').statusCode() == 404
    }

    def "the same request gives the same answer"() {
        expect:
        call('POST', '/recommendations', pnrsJson).body() == call('POST', '/recommendations', pnrsJson).body()
    }
}
