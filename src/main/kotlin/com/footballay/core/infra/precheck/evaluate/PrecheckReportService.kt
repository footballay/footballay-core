package com.footballay.core.infra.precheck.evaluate

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.persistence.repository.PrecheckPollRow
import com.footballay.core.infra.precheck.poll.RawContent
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.source.apisports.AsFixtureResponse
import com.footballay.core.infra.precheck.source.apisports.AsObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SmFixtureResponse
import com.footballay.core.infra.precheck.source.sportmonks.SmObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksObservationSource
import com.footballay.core.logger
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

/**
 * S3 원문 전체를 시간순으로 다시 매핑해 판정하고, 결과를 target.report에 저장합니다.
 * poller가 종료 관측과 POST 체크포인트마다 부르고, 관리자도 다시 계산을 요청할 수 있습니다.
 * 원문은 S3에 남아 있으므로 규칙을 고친 뒤 지난 경기도 다시 계산할 수 있습니다.
 */
@Service
class PrecheckReportService(
    private val targetRepository: FixturePrecheckTargetRepository,
    private val pollRepository: FixturePrecheckPollRepository,
    private val rawStore: PrecheckRawStore,
    private val objectMapper: ObjectMapper,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    fun computeAndSave(targetId: Long): SavedReport {
        val report = compute(targetId)
        val json = objectMapper.writeValueAsString(report)
        val computedAt = Instant.now(clock)
        targetRepository.updateReport(targetId, json, computedAt)
        log.info("Precheck report saved. targetId={}, bytes={}", targetId, json.length)
        return SavedReport(computedAt, json)
    }

    fun saved(targetId: Long): SavedReport? {
        val target =
            targetRepository.findById(targetId).orElseThrow {
                NoSuchElementException("target $targetId 가 없습니다.")
            }
        val report = target.report ?: return null
        return SavedReport(target.reportComputedAt, report)
    }

    fun compute(targetId: Long): PrecheckReport {
        val target =
            targetRepository.findWithFixturesById(targetId) ?: throw NoSuchElementException("target $targetId 가 없습니다.")
        val asFixtureId = target.apisportsFixture.providerFixtureId
        val entries = pollRepository.findRows(targetId, null).map { toEntry(it, asFixtureId) }
        val scheduled = listOfNotNull(target.sportmonksFixture.kickoffAt, target.apisportsFixture.kickoffAt).minOrNull()
        return PrecheckEvaluator.evaluate(scheduled, entries)
    }

    private fun toEntry(
        poll: PrecheckPollRow,
        asFixtureId: Long,
    ) = TimelineEntry(
        provider = poll.provider,
        phase = poll.phase,
        requestedAt = poll.requestedAt,
        durationMs = poll.durationMs,
        httpStatus = poll.httpStatus,
        errorCode = poll.errorCode,
        rateLimitRemaining = poll.rateLimitRemaining,
        contentHash = poll.contentHash,
        observation = poll.rawObjectKey?.let { observe(poll, it, asFixtureId) },
    )

    private fun observe(
        poll: PrecheckPollRow,
        key: String,
        asFixtureId: Long,
    ): FixtureObservation? =
        runCatching {
            val raw = RawContent.gunzip(rawStore.get(key))
            when (poll.provider) {
                PrecheckProvider.SPORTMONKS ->
                    objectMapper.readValue(raw, SmFixtureResponse::class.java).data?.let {
                        SmObservationMapper.map(
                            it,
                            poll.requestedAt,
                            SportmonksObservationSource.includeFor(poll.phase),
                        )
                    }
                PrecheckProvider.API_SPORTS ->
                    objectMapper.readValue(raw, AsFixtureResponse::class.java).response?.firstOrNull()?.let {
                        AsObservationMapper.map(it, asFixtureId, poll.requestedAt)
                    }
            }
        }.onFailure { log.warn("Precheck raw re-mapping failed. pollId={}, key={}", poll.id, key, it) }.getOrNull()
}

data class SavedReport(
    val computedAt: Instant?,
    val json: String,
)
