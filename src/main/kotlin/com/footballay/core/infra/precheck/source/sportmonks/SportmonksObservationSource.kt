package com.footballay.core.infra.precheck.source.sportmonks

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.source.CallRecord
import com.footballay.core.infra.precheck.source.ObservationSource
import com.footballay.core.infra.precheck.source.SourceResult
import org.springframework.stereotype.Component

@Component
class SportmonksObservationSource(
    private val client: SportmonksClient,
) : ObservationSource {
    override val provider = PrecheckProvider.SPORTMONKS

    override fun observe(
        providerFixtureId: Long,
        phase: PrecheckPhase,
    ): SourceResult {
        val include = includeFor(phase)
        val call = client.fetchFixture(providerFixtureId, include)
        val fixture = call.response?.data
        return SourceResult(
            observation = fixture?.let { SmObservationMapper.map(it, call.requestedAt, include) },
            rawJson = call.rawJson,
            call =
                CallRecord(
                    requestedAt = call.requestedAt,
                    durationMs = call.durationMs,
                    httpStatus = call.httpStatus,
                    errorCode = call.errorCode ?: if (call.response != null && fixture == null) "EMPTY_DATA" else null,
                    rateLimitRemaining = call.rateLimitRemaining,
                ),
        )
    }

    companion object {
        /** PRE는 라인업 공개만 보므로 가볍게 묻습니다(약 12KB). */
        const val INCLUDE_PRE = "participants;lineups;metadata"

        /** LIVE·POST. include 8개 이하 한 번 호출이 실측으로 허용됩니다. */
        const val INCLUDE_FULL = "participants;lineups.details;metadata;scores;events;statistics;periods"

        fun includeFor(phase: PrecheckPhase): String =
            when (phase) {
                PrecheckPhase.PRE -> INCLUDE_PRE
                PrecheckPhase.LIVE, PrecheckPhase.POST -> INCLUDE_FULL
            }
    }
}
