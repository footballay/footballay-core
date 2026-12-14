package com.footballay.core.infra.precheck.source

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.FixtureObservation
import java.time.Instant

/** "경기 id를 줄 테니 지금 모습을 줘." provider별 구현이 하나씩 있습니다. */
interface ObservationSource {
    val provider: PrecheckProvider

    fun observe(
        providerFixtureId: Long,
        phase: PrecheckPhase,
    ): SourceResult
}

/**
 * 호출 1회의 결과입니다. 호출이 실패해도 [call]은 항상 채웁니다.
 * [observation]은 응답을 해석하지 못했으면 null입니다.
 */
data class SourceResult(
    val observation: FixtureObservation?,
    val rawJson: String?,
    val call: CallRecord,
)

data class CallRecord(
    val requestedAt: Instant,
    val durationMs: Long,
    val httpStatus: Int?,
    val errorCode: String?,
    val rateLimitRemaining: Int?,
)
