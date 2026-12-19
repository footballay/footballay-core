package com.footballay.core.infra.precheck.quality

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.evaluate.PrecheckReport
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.logger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class PrecheckQualityService(
    private val targetRepository: FixturePrecheckTargetRepository,
    objectMapper: ObjectMapper,
) {
    private val log = logger()

    // 판정 필드를 지운 뒤에도 지난 리포트를 읽을 수 있게 모르는 필드는 건너뜁니다. 형식이 바뀐 필드는 읽지 못하므로 recompute가 필요합니다.
    private val reportReader =
        objectMapper.readerFor(PrecheckReport::class.java).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    fun headline(target: FixturePrecheckTarget): ReportHeadline? = read(target)?.let(PrecheckQuality::headline)

    /** [from]·[to]는 킥오프 기준이고 둘 다 비우면 전체입니다. 끝난(DONE) 경기만 차트에 넣고, 나머지는 이유별로 셉니다. */
    @Transactional(readOnly = true)
    fun quality(
        from: Instant?,
        to: Instant?,
    ): QualityData {
        val targets =
            targetRepository
                .findWithFixturesByStatusIn(FINISHED_STATUSES)
                .map { it to TargetRegistrationService.kickoffOf(it) }
                .filter { (_, kickoff) -> inRange(kickoff, from, to) }
                .sortedWith(compareBy(nullsLast()) { (_, kickoff) -> kickoff })

        val excluded = EXCLUDED_REASONS.associateWith { 0 }.toMutableMap()
        val matches = mutableListOf<QualityMatch>()
        targets.forEach { (target, kickoff) ->
            if (target.status != PrecheckTargetStatus.DONE) {
                excluded.merge(target.status.name, 1, Int::plus)
                return@forEach
            }
            if (target.report == null) {
                excluded.merge(NO_REPORT, 1, Int::plus)
                return@forEach
            }
            val report = read(target)
            if (report == null) {
                excluded.merge(REPORT_UNREADABLE, 1, Int::plus)
                return@forEach
            }
            matches += QualityMatch(MatchRef(target.id!!, kickoff, label(target)), report)
        }
        return PrecheckQuality.assemble(from, to, matches, excluded)
    }

    private fun read(target: FixturePrecheckTarget): PrecheckReport? {
        val json = target.report ?: return null
        return runCatching { reportReader.readValue<PrecheckReport>(json) }
            .onFailure {
                log.warn("Precheck report unreadable, recompute needed. targetId={}, error={}", target.id, it.message)
            }
            .getOrNull()
    }

    private fun inRange(
        kickoff: Instant?,
        from: Instant?,
        to: Instant?,
    ): Boolean {
        if (from == null && to == null) return true
        if (kickoff == null) return false
        return (from == null || !kickoff.isBefore(from)) && (to == null || kickoff.isBefore(to))
    }

    companion object {
        const val NO_REPORT = "NO_REPORT"
        const val REPORT_UNREADABLE = "REPORT_UNREADABLE"

        private val FINISHED_STATUSES =
            listOf(
                PrecheckTargetStatus.DONE,
                PrecheckTargetStatus.NOT_PLAYED,
                PrecheckTargetStatus.CANCELLED,
                PrecheckTargetStatus.BUDGET_EXHAUSTED,
            )

        private val EXCLUDED_REASONS =
            listOf(
                PrecheckTargetStatus.NOT_PLAYED.name,
                PrecheckTargetStatus.CANCELLED.name,
                PrecheckTargetStatus.BUDGET_EXHAUSTED.name,
                NO_REPORT,
                REPORT_UNREADABLE,
            )

        fun label(target: FixturePrecheckTarget): String {
            val sm = target.sportmonksFixture
            val apiSports = target.apisportsFixture
            val home = sm.homeTeamName ?: apiSports.homeTeamName ?: "?"
            val away = sm.awayTeamName ?: apiSports.awayTeamName ?: "?"
            return "$home–$away"
        }
    }
}
