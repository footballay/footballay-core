package com.footballay.core.infra.precheck.source.apisports

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.apisports.shared.fetch.ApiSportsV3Fetcher
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.source.CallRecord
import com.footballay.core.infra.precheck.source.ObservationSource
import com.footballay.core.infra.precheck.source.SourceResult
import com.footballay.core.logger
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClientResponseException
import java.time.Clock
import java.time.Instant

/**
 * 기존 [ApiSportsV3Fetcher.fetchFixtureSingle]을 그대로 씁니다. phase와 무관하게 같은 요청입니다.
 *
 * fetcher가 원문 대신 DTO를 돌려주므로 [SourceResult.rawJson]은 DTO를 다시 직렬화한 값입니다.
 * DTO에 없는 필드는 빠집니다. 원문은 기존 DQ raw 수집 경로에 남습니다.
 */
@Component
class ApiSportsObservationSource(
    private val fetcher: ApiSportsV3Fetcher,
    private val objectMapper: ObjectMapper,
) : ObservationSource {
    private val log = logger()
    private val clock: Clock = Clock.systemUTC()

    override val provider = PrecheckProvider.API_SPORTS

    override fun observe(
        providerFixtureId: Long,
        phase: PrecheckPhase,
    ): SourceResult {
        val requestedAt = Instant.now(clock)
        val startNanos = System.nanoTime()
        return try {
            val envelope = fetcher.fetchFixtureSingle(providerFixtureId)
            val single = envelope.response.firstOrNull()
            val errorCode =
                when {
                    envelope.errors.isNotEmpty() -> "API_ERRORS"
                    single == null -> "EMPTY_RESPONSE"
                    else -> null
                }
            SourceResult(
                observation = single?.let { AsObservationMapper.map(it, requestedAt) },
                rawJson = objectMapper.writeValueAsString(envelope),
                call = CallRecord(requestedAt, elapsedMs(startNanos), 200, errorCode, rateLimitRemaining = null),
            )
        } catch (ex: RestClientResponseException) {
            SourceResult(
                observation = null,
                rawJson = ex.responseBodyAsString.takeIf { it.isNotBlank() },
                call =
                    CallRecord(
                        requestedAt,
                        elapsedMs(startNanos),
                        ex.statusCode.value(),
                        "HTTP_${ex.statusCode.value()}",
                        rateLimitRemaining = null,
                    ),
            )
        } catch (ex: Exception) {
            log.warn("ApiSports fixture call failed. fixtureId={}", providerFixtureId, ex)
            SourceResult(
                observation = null,
                rawJson = null,
                call =
                    CallRecord(
                        requestedAt,
                        elapsedMs(startNanos),
                        null,
                        ex.javaClass.simpleName,
                        rateLimitRemaining = null,
                    ),
            )
        }
    }

    private fun elapsedMs(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000
}
