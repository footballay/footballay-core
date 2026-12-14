package com.footballay.core.infra.precheck.source.sportmonks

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

class SportmonksObservationSourceTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC)
    private val builder = RestClient.builder().baseUrl("https://api.sportmonks.com/v3")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val source =
        SportmonksObservationSource(SportmonksClient(builder.build(), PrecheckTestJson.objectMapper, clock))

    @Test
    @DisplayName("LIVE는 FULL include로 호출하고 rate_limit.remaining과 raw를 남긴다")
    fun observesWithFullInclude() {
        server
            .expect(
                requestTo(
                    "https://api.sportmonks.com/v3/football/fixtures/19735082" +
                        "?include=participants;lineups.details;metadata;scores;events;statistics;periods",
                ),
            ).andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(PrecheckTestJson.read("sm_fixture_19735082_ft.json"), MediaType.APPLICATION_JSON))

        val result = source.observe(19735082L, PrecheckPhase.LIVE)

        server.verify()
        assertThat(result.call.httpStatus).isEqualTo(200)
        assertThat(result.call.errorCode).isNull()
        assertThat(result.call.rateLimitRemaining).isEqualTo(179)
        assertThat(result.call.requestedAt).isEqualTo(clock.instant())
        assertThat(result.rawJson).contains("\"rate_limit\"")
        assertThat(result.observation?.status).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(result.observation?.observedAt).isEqualTo(clock.instant())
    }

    @Test
    @DisplayName("PRE는 가벼운 include로 호출한다")
    fun observesWithPreInclude() {
        server
            .expect(
                requestTo(
                    "https://api.sportmonks.com/v3/football/fixtures/19722060?include=participants;lineups;metadata",
                ),
            ).andRespond(withSuccess(PrecheckTestJson.read("sm_fixture_19722060_pre.json"), MediaType.APPLICATION_JSON))

        val result = source.observe(19722060L, PrecheckPhase.PRE)

        server.verify()
        assertThat(result.observation?.lineups).hasSize(2)
        assertThat(result.observation?.events).isNull()
    }

    @Test
    @DisplayName("429는 예외 없이 HTTP 코드·앱 코드·헤더의 남은 횟수를 기록한다")
    fun recordsRateLimitError() {
        val headers = HttpHeaders().apply { set("x-ratelimit-remaining", "0") }
        server
            .expect(
                requestTo("https://api.sportmonks.com/v3/football/fixtures/1?include=participants;lineups;metadata"),
            )
            .andRespond(
                withStatus(HttpStatus.TOO_MANY_REQUESTS)
                    .headers(headers)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("""{"message":"You have reached the rate limit","code":5005}"""),
            )

        val result = source.observe(1L, PrecheckPhase.PRE)

        assertThat(result.observation).isNull()
        assertThat(result.call.httpStatus).isEqualTo(429)
        assertThat(result.call.errorCode).isEqualTo("HTTP_429:5005")
        assertThat(result.call.rateLimitRemaining).isEqualTo(0)
    }

    @Test
    @DisplayName("401처럼 앱 코드가 없는 에러 body는 HTTP 코드만 남긴다")
    fun recordsAuthError() {
        server
            .expect(
                requestTo("https://api.sportmonks.com/v3/football/fixtures/1?include=participants;lineups;metadata"),
            )
            .andRespond(
                withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("""{"message":"Invalid token provided"}"""),
            )

        val result = source.observe(1L, PrecheckPhase.PRE)

        assertThat(result.call.httpStatus).isEqualTo(401)
        assertThat(result.call.errorCode).isEqualTo("HTTP_401")
        assertThat(result.rawJson).contains("Invalid token")
    }
}
