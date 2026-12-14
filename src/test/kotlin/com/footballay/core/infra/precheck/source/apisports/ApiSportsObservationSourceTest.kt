package com.footballay.core.infra.precheck.source.apisports

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.source.PrecheckTestJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ApiSportsObservationSourceTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC)
    private val builder = RestClient.builder().baseUrl("https://v3.football.api-sports.io")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val source =
        ApiSportsObservationSource(ApiSportsPrecheckClient(builder.build(), PrecheckTestJson.objectMapper, clock))

    @Test
    @DisplayName("원문을 그대로 남기고 일 한도 남은 횟수를 기록한다")
    fun observesFixtureKeepingRawJson() {
        val raw = PrecheckTestJson.read("as_fixture_1575255_ft.json")
        val headers = HttpHeaders().apply { set("X-Ratelimit-Requests-Remaining", "7480") }
        server
            .expect(requestTo("https://v3.football.api-sports.io/fixtures?id=1575255"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(raw, MediaType.APPLICATION_JSON).headers(headers))

        val result = source.observe(1575255L, PrecheckPhase.LIVE)

        server.verify()
        assertThat(result.rawJson).isEqualTo(raw)
        assertThat(result.call.httpStatus).isEqualTo(200)
        assertThat(result.call.errorCode).isNull()
        assertThat(result.call.rateLimitRemaining).isEqualTo(7480)
        assertThat(result.call.requestedAt).isEqualTo(clock.instant())
        assertThat(result.observation?.status).isEqualTo(NormalizedStatus.FINISHED)
    }

    @Test
    @DisplayName("200이어도 errors 객체가 있으면 API_ERRORS로 기록한다")
    fun recordsEnvelopeErrors() {
        server
            .expect(requestTo("https://v3.football.api-sports.io/fixtures?id=1"))
            .andRespond(
                withSuccess(
                    """{"get":"fixtures","errors":{"requests":"You have reached the request limit for the day"},"results":0,"response":[]}""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        val result = source.observe(1L, PrecheckPhase.PRE)

        assertThat(result.observation).isNull()
        assertThat(result.call.errorCode).isEqualTo("API_ERRORS")
        assertThat(result.rawJson).contains("request limit")
    }

    @Test
    @DisplayName("빈 response는 EMPTY_RESPONSE로 기록한다")
    fun recordsEmptyResponse() {
        server
            .expect(requestTo("https://v3.football.api-sports.io/fixtures?id=2"))
            .andRespond(
                withSuccess("""{"get":"fixtures","errors":[],"results":0,"response":[]}""", MediaType.APPLICATION_JSON),
            )

        val result = source.observe(2L, PrecheckPhase.PRE)

        assertThat(result.observation).isNull()
        assertThat(result.call.errorCode).isEqualTo("EMPTY_RESPONSE")
    }

    @Test
    @DisplayName("HTTP 에러는 예외 없이 상태 코드를 기록한다")
    fun recordsHttpError() {
        server
            .expect(requestTo("https://v3.football.api-sports.io/fixtures?id=3"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))

        val result = source.observe(3L, PrecheckPhase.LIVE)

        assertThat(result.observation).isNull()
        assertThat(result.call.httpStatus).isEqualTo(429)
        assertThat(result.call.errorCode).isEqualTo("HTTP_429")
    }
}
