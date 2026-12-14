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

    /** 후보 목록용 리그·시즌 전체 일정입니다. 응답 형태가 `/fixtures?id=`와 같아 같은 DTO로 읽습니다. */
    fun fetchFixturesOfLeague(
        leagueId: Long,
        season: Int,
    ): AsLeagueFixturesCall {
        val (status, body) =
            restClient
                .get()
                .uri { it.path("/fixtures").queryParam("league", leagueId).queryParam("season", season).build() }
                .exchange { _, response ->
                    response.statusCode.value() to response.body.readAllBytes().toString(Charsets.UTF_8)
                }!!
        if (status !in 200..299) {
            return AsLeagueFixturesCall(null, "HTTP_$status")
        }
        val parsed = objectMapper.readValue(body, AsFixtureResponse::class.java)
        val errorCode = if (parsed.errors != null && !parsed.errors.isEmpty) "API_ERRORS" else null
        return AsLeagueFixturesCall(parsed, errorCode)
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

data class AsLeagueFixturesCall(
    val response: AsFixtureResponse?,
    val errorCode: String?,
)
