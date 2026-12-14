package com.footballay.core.infra.precheck.source.sportmonks

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.logger
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Instant

/**
 * Sportmonks HTTP 호출만 합니다. 4xx/5xx도 예외로 던지지 않고 상태 코드와 body를 돌려줍니다.
 * 인증은 `Authorization: {token}`이며 Bearer 접두어를 붙이면 401입니다(실측).
 */
class SportmonksClient(
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) {
    private val log = logger()

    fun fetchFixture(
        fixtureId: Long,
        include: String,
    ): SmCall {
        val requestedAt = Instant.now(clock)
        val startNanos = System.nanoTime()
        return try {
            val (status, body, headerRemaining) =
                restClient
                    .get()
                    .uri { it.path("/football/fixtures/{id}").queryParam("include", include).build(fixtureId) }
                    .exchange { _, response ->
                        Triple(
                            response.statusCode.value(),
                            response.body.readAllBytes().toString(Charsets.UTF_8),
                            response.headers.getFirst("x-ratelimit-remaining")?.toIntOrNull(),
                        )
                    }!!
            val durationMs = elapsedMs(startNanos)
            if (status in 200..299) {
                val parsed = objectMapper.readValue(body, SmFixtureResponse::class.java)
                val remaining = parsed.rateLimit?.remaining ?: headerRemaining
                SmCall(requestedAt, durationMs, status, body, parsed, remaining, errorCode = null)
            } else {
                SmCall(
                    requestedAt,
                    durationMs,
                    status,
                    body,
                    null,
                    headerRemaining,
                    errorCode = errorCode(status, body),
                )
            }
        } catch (ex: Exception) {
            log.warn("Sportmonks fixture call failed. fixtureId={}, include={}", fixtureId, include, ex)
            SmCall(requestedAt, elapsedMs(startNanos), null, null, null, null, errorCode = ex.javaClass.simpleName)
        }
    }

    /** 후보 목록용 시즌 일정입니다. Stage 버킷을 써서 Fixture 예산을 깎지 않습니다. */
    fun fetchSeasonSchedule(seasonId: Long): SmScheduleCall {
        val (status, body) =
            restClient
                .get()
                .uri { it.path("/football/schedules/seasons/{id}").build(seasonId) }
                .exchange { _, response ->
                    response.statusCode.value() to response.body.readAllBytes().toString(Charsets.UTF_8)
                }!!
        if (status !in 200..299) {
            return SmScheduleCall(null, errorCode(status, body))
        }
        return SmScheduleCall(objectMapper.readValue(body, SmScheduleResponse::class.java), null)
    }

    private fun errorCode(
        status: Int,
        body: String,
    ): String {
        val appCode = runCatching { objectMapper.readValue(body, SmErrorResponse::class.java).code }.getOrNull()
        return if (appCode != null) "HTTP_$status:$appCode" else "HTTP_$status"
    }

    private fun elapsedMs(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000
}

data class SmCall(
    val requestedAt: Instant,
    val durationMs: Long,
    val httpStatus: Int?,
    val rawJson: String?,
    val response: SmFixtureResponse?,
    val rateLimitRemaining: Int?,
    val errorCode: String?,
)

data class SmScheduleCall(
    val response: SmScheduleResponse?,
    val errorCode: String?,
)
