package com.footballay.core.infra.precheck.source.apisports

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.source.CallRecord
import com.footballay.core.infra.precheck.source.ObservationSource
import com.footballay.core.infra.precheck.source.SourceResult
import org.springframework.stereotype.Component

/** ApiSports는 섹션을 고를 수 없어 phase와 무관하게 같은 요청입니다. */
@Component
class ApiSportsObservationSource(
    private val client: ApiSportsPrecheckClient,
) : ObservationSource {
    override val provider = PrecheckProvider.API_SPORTS

    override fun observe(
        providerFixtureId: Long,
        phase: PrecheckPhase,
    ): SourceResult {
        val call = client.fetchFixture(providerFixtureId)
        val fixture = call.response?.response?.firstOrNull()
        return SourceResult(
            observation = fixture?.let { AsObservationMapper.map(it, providerFixtureId, call.requestedAt) },
            rawJson = call.rawJson,
            call =
                CallRecord(
                    requestedAt = call.requestedAt,
                    durationMs = call.durationMs,
                    httpStatus = call.httpStatus,
                    errorCode = call.errorCode,
                    rateLimitRemaining = call.dailyRemaining,
                ),
        )
    }
}
