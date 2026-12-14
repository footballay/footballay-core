package com.footballay.core.infra.precheck.source.apisports

import com.fasterxml.jackson.core.type.TypeReference
import com.footballay.core.infra.apisports.shared.fetch.ApiSportsV3Fetcher
import com.footballay.core.infra.apisports.shared.fetch.response.ApiSportsFixture
import com.footballay.core.infra.apisports.shared.fetch.response.ApiSportsV3Envelope
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.source.PrecheckTestJson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import java.net.SocketTimeoutException

class ApiSportsObservationSourceTest {
    private val fetcher = mockk<ApiSportsV3Fetcher>()
    private val source = ApiSportsObservationSource(fetcher, PrecheckTestJson.objectMapper)

    private val envelope: ApiSportsV3Envelope<ApiSportsFixture.Single> =
        PrecheckTestJson.objectMapper.readValue(
            PrecheckTestJson.read("as_fixture_1575255_ft.json"),
            object : TypeReference<ApiSportsV3Envelope<ApiSportsFixture.Single>>() {},
        )

    @Test
    @DisplayName("성공 응답은 관측과 다시 직렬화한 raw를 돌려준다")
    fun observesFixture() {
        every { fetcher.fetchFixtureSingle(1575255L) } returns envelope

        val result = source.observe(1575255L, PrecheckPhase.LIVE)

        assertThat(result.call.httpStatus).isEqualTo(200)
        assertThat(result.call.errorCode).isNull()
        assertThat(result.observation?.status).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(result.rawJson).contains("\"fixtures\"")
    }

    @Test
    @DisplayName("빈 response는 관측 없이 EMPTY_RESPONSE로 기록한다")
    fun recordsEmptyResponse() {
        every { fetcher.fetchFixtureSingle(1L) } returns envelope.copy(results = 0, response = emptyList())

        val result = source.observe(1L, PrecheckPhase.PRE)

        assertThat(result.observation).isNull()
        assertThat(result.call.errorCode).isEqualTo("EMPTY_RESPONSE")
    }

    @Test
    @DisplayName("HTTP 에러와 네트워크 예외는 던지지 않고 기록한다")
    fun recordsFailures() {
        every { fetcher.fetchFixtureSingle(2L) } throws
            HttpClientErrorException.create(
                HttpStatus.TOO_MANY_REQUESTS,
                "Too Many Requests",
                HttpHeaders.EMPTY,
                ByteArray(0),
                null,
            )
        every { fetcher.fetchFixtureSingle(3L) } throws SocketTimeoutException("read timed out")

        val rateLimited = source.observe(2L, PrecheckPhase.LIVE)
        val timedOut = source.observe(3L, PrecheckPhase.LIVE)

        assertThat(rateLimited.call.httpStatus).isEqualTo(429)
        assertThat(rateLimited.call.errorCode).isEqualTo("HTTP_429")
        assertThat(timedOut.call.httpStatus).isNull()
        assertThat(timedOut.call.errorCode).isEqualTo("SocketTimeoutException")
    }
}
