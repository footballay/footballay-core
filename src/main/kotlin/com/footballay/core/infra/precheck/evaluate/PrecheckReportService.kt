package com.footballay.core.infra.precheck.evaluate

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckPoll
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.poll.RawContent
import com.footballay.core.infra.precheck.source.apisports.AsFixtureResponse
import com.footballay.core.infra.precheck.source.apisports.AsObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SmFixtureResponse
import com.footballay.core.infra.precheck.source.sportmonks.SmObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksObservationSource
import com.footballay.core.logger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 저장된 원문을 다시 매핑해 판정 리포트를 만듭니다. 결과는 저장하지 않고 조회할 때마다 계산합니다.
 * 매퍼나 규칙을 고친 뒤 다시 부르면 지난 경기도 새 기준으로 계산됩니다.
 */
@Service
class PrecheckReportService(
    private val targetRepository: FixturePrecheckTargetRepository,
    private val pollRepository: FixturePrecheckPollRepository,
    private val objectMapper: ObjectMapper,
) {
    private val log = logger()

    @Transactional(readOnly = true)
    fun report(targetId: Long): PrecheckReport {
        val target =
            targetRepository.findWithFixturesById(targetId) ?: throw NoSuchElementException("target $targetId 가 없습니다.")
        val asFixtureId = target.apisportsFixture.providerFixtureId
        val entries = pollRepository.findByTargetIdOrderByRequestedAtAscIdAsc(targetId).map { toEntry(it, asFixtureId) }
        val scheduled = listOfNotNull(target.sportmonksFixture.kickoffAt, target.apisportsFixture.kickoffAt).minOrNull()
        return PrecheckEvaluator.evaluate(scheduled, entries)
    }

    private fun toEntry(
        poll: FixturePrecheckPoll,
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
        observation = poll.rawGzip?.let { observe(poll, RawContent.gunzip(it), asFixtureId) },
    )

    private fun observe(
        poll: FixturePrecheckPoll,
        raw: String,
        asFixtureId: Long,
    ): FixtureObservation? =
        runCatching {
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
        }.onFailure { log.warn("Precheck raw re-mapping failed. pollId={}", poll.id, it) }.getOrNull()
}
