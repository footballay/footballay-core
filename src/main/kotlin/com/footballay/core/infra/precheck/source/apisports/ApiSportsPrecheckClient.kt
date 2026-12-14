package com.footballay.core.infra.precheck.source.apisports

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.logger
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Instant

/**
 * pre-check 전용 ApiSports 호출기입니다. 기존 `ApiSportsV3FetchImpl`의 호출부만 옮겨 왔고 공용 fetcher를 거치지 않습니다.
 * 원문 문자열을 그대로 돌려주고, 4xx/5xx·네트워크 오류도 예외 없이 기록합니다.
 * 기존 DQ raw 수집 경로도 타지 않습니다.
 */
class ApiSportsPrecheckClient(
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) {
    private val log = logger()

    fun fetchFixture(fixtureId: Long): AsCall {
        val requestedAt = Instant.now(clock)
        val startNanos = System.nanoTime()
        return try {
            val (status, body, dailyRemaining) =
                restClient
                    .get()
                    .uri { it.path("/fixtures").queryParam("id", fixtureId).build() }
                    .exchange { _, response ->
                        Triple(
                            response.statusCode.value(),
                            response.body.readAllBytes().toString(Charsets.UTF_8),
                            response.headers.getFirst("x-ratelimit-requests-remaining")?.toIntOrNull(),
                        )
                    }!!
            val durationMs = elapsedMs(startNanos)
            if (status !in 200..299) {
                return AsCall(requestedAt, durationMs, status, body, null, dailyRemaining, "HTTP_$status")
            }
            val parsed = objectMapper.readValue(body, AsFixtureResponse::class.java)
            val errorCode =
                when {
                    parsed.errors != null && !parsed.errors.isEmpty -> "API_ERRORS"
                    parsed.response.isNullOrEmpty() -> "EMPTY_RESPONSE"
                    else -> null
                }
            AsCall(requestedAt, durationMs, status, body, parsed, dailyRemaining, errorCode)
        } catch (ex: Exception) {
            log.warn("ApiSports precheck fixture call failed. fixtureId={}", fixtureId, ex)
            AsCall(requestedAt, elapsedMs(startNanos), null, null, null, null, ex.javaClass.simpleName)
        }
    }

    private fun elapsedMs(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000
}

/** [dailyRemaining]은 `X-Ratelimit-Requests-Remaining`(일 한도 기준 남은 횟수)입니다. */
data class AsCall(
    val requestedAt: Instant,
    val durationMs: Long,
    val httpStatus: Int?,
    val rawJson: String?,
    val response: AsFixtureResponse?,
    val dailyRemaining: Int?,
    val errorCode: String?,
)
