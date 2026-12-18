package com.footballay.core.infra.precheck.quality

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonUnwrapped
import com.footballay.core.infra.precheck.evaluate.PrecheckReport
import com.footballay.core.infra.precheck.evaluate.ProviderReport
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import java.time.Instant

/** provider 한 쌍의 값입니다. 차트에서 시리즈 키로 바로 쓰도록 JSON 키를 sm, as로 고정합니다. */
data class Sides<T>(
    val sm: T?,
    @get:JsonProperty("as") val apiSports: T?,
)

/** (ApiSports − Sportmonks) 처음 관측 시각 차이, 초. 양수면 Sportmonks가 빨랐습니다. */
data class LiveDiff(
    val inPlay: Long?,
    val halfTime: Long?,
    val secondHalf: Long?,
    val finished: Long?,
)

data class IssueCounts(
    val smOnlyRegressions: Int,
    val asOnlyRegressions: Int,
    val smEventMutations: Int,
    val asEventMutations: Int,
    val smScoreEventMismatch: Boolean,
    val asScoreEventMismatch: Boolean,
)

data class ApiFigures(
    val smP95Ms: Int?,
    val asP95Ms: Int?,
    val smErrors: Int,
    val asErrors: Int,
    val smMinRateLimit: Int?,
)

/** 경기 목록 한 줄에 붙이는 판정 요약입니다. 값은 모두 저장된 리포트에서 그대로 옮깁니다. */
data class ReportHeadline(
    val finalScore: Sides<String>,
    val scoreAgreed: Boolean?,
    val lineupLeadMinutes: Sides<Long>,
    val liveDiffSeconds: LiveDiff,
    val convergenceMinutes: Sides<Long>,
    val statCoverageAtFinish: Sides<Double>,
    val issues: IssueCounts,
    val api: ApiFigures,
)

data class MatchRef(
    val targetId: Long,
    val kickoffAt: Instant?,
    val label: String,
)

/** 차트 한 점(= 경기 1개)입니다. 경기 정보와 값을 한 객체에 펼쳐 Recharts `data`에 그대로 넣을 수 있게 합니다. */
data class QualityRow<T : Any>(
    @get:JsonUnwrapped val match: MatchRef,
    @get:JsonUnwrapped val value: T,
)

data class ScoreChangePoint(
    @get:JsonUnwrapped val match: MatchRef,
    val score: String,
    val diffSeconds: Long?,
)

/** 그 통계 항목을 한 번이라도 준 경기 수입니다. 분모는 [QualityData.matchCount]입니다. */
data class StatAvailability(
    val stat: String,
    val sm: Int,
    @get:JsonProperty("as") val apiSports: Int,
)

data class QualityData(
    val from: Instant?,
    val to: Instant?,
    val matchCount: Int,
    val excluded: Map<String, Int>,
    val lineupLeadMinutes: List<QualityRow<Sides<Long>>>,
    val liveDiffSeconds: List<QualityRow<LiveDiff>>,
    val scoreChangeDiffSeconds: List<ScoreChangePoint>,
    val convergenceMinutes: List<QualityRow<Sides<Long>>>,
    val statCoverageAtFinish: List<QualityRow<Sides<Double>>>,
    val statAvailability: List<StatAvailability>,
    val issues: List<QualityRow<IssueCounts>>,
    val api: List<QualityRow<ApiFigures>>,
)

data class QualityMatch(
    val match: MatchRef,
    val report: PrecheckReport,
)

/**
 * 저장된 리포트에서 차트용 값을 꺼냅니다. 경기별 값만 옮기고 중앙값 같은 집계는 하지 않습니다(화면에서 그립니다).
 * 값이 없으면 null로 두어 차트에서도 빈칸으로 보이게 합니다.
 */
object PrecheckQuality {
    fun headline(report: PrecheckReport): ReportHeadline {
        val sm = report.providers.getValue(PrecheckProvider.SPORTMONKS)
        val apiSports = report.providers.getValue(PrecheckProvider.API_SPORTS)
        val finalScore =
            Sides(
                report.comparison.finalScore[PrecheckProvider.SPORTMONKS],
                report.comparison.finalScore[PrecheckProvider.API_SPORTS],
            )
        val milestones = report.comparison.milestones.associateBy({ it.name }, { it.diffSeconds })
        return ReportHeadline(
            finalScore = finalScore,
            scoreAgreed = finalScore.sm?.let { sm -> finalScore.apiSports?.let { sm == it } },
            // 비교 milestone과 같은 기준입니다. Sportmonks는 예상 라인업을 먼저 주므로 확정 시점을 씁니다.
            lineupLeadMinutes = Sides(sm.lineup.confirmedLeadMinutes, apiSports.lineup.leadMinutes),
            liveDiffSeconds =
                LiveDiff(
                    inPlay = milestones["inPlayFirstSeen"],
                    halfTime = milestones["halfTimeFirstSeen"],
                    secondHalf = milestones["secondHalfFirstSeen"],
                    finished = milestones["finishedFirstSeen"],
                ),
            convergenceMinutes =
                Sides(sm.post.lastContentChangeAfterFinishMinutes, apiSports.post.lastContentChangeAfterFinishMinutes),
            statCoverageAtFinish = Sides(coverage(sm), coverage(apiSports)),
            issues =
                IssueCounts(
                    smOnlyRegressions = sm.issues.cumulativeStatRegressions.onlyThisProvider.size,
                    asOnlyRegressions = apiSports.issues.cumulativeStatRegressions.onlyThisProvider.size,
                    smEventMutations = sm.issues.eventMutations.size,
                    asEventMutations = apiSports.issues.eventMutations.size,
                    smScoreEventMismatch = sm.issues.scoreEventMismatch != null,
                    asScoreEventMismatch = apiSports.issues.scoreEventMismatch != null,
                ),
            api =
                ApiFigures(
                    smP95Ms = sm.api.durationP95Ms,
                    asP95Ms = apiSports.api.durationP95Ms,
                    smErrors = sm.api.errors.values.sum(),
                    asErrors = apiSports.api.errors.values.sum(),
                    smMinRateLimit = sm.api.minRateLimitRemaining,
                ),
        )
    }

    fun assemble(
        from: Instant?,
        to: Instant?,
        matches: List<QualityMatch>,
        excluded: Map<String, Int>,
    ): QualityData {
        val rows = matches.map { it.match to headline(it.report) }
        return QualityData(
            from = from,
            to = to,
            matchCount = matches.size,
            excluded = excluded,
            lineupLeadMinutes = rows.map { (m, h) -> QualityRow(m, h.lineupLeadMinutes) },
            liveDiffSeconds = rows.map { (m, h) -> QualityRow(m, h.liveDiffSeconds) },
            scoreChangeDiffSeconds = matches.flatMap(::scoreChanges),
            convergenceMinutes = rows.map { (m, h) -> QualityRow(m, h.convergenceMinutes) },
            statCoverageAtFinish = rows.map { (m, h) -> QualityRow(m, h.statCoverageAtFinish) },
            statAvailability =
                CanonicalMetric.entries.map { metric ->
                    StatAvailability(
                        stat = metric.name,
                        sm = matches.count { metric.name in it.statsSeen(PrecheckProvider.SPORTMONKS) },
                        apiSports = matches.count { metric.name in it.statsSeen(PrecheckProvider.API_SPORTS) },
                    )
                },
            issues = rows.map { (m, h) -> QualityRow(m, h.issues) },
            api = rows.map { (m, h) -> QualityRow(m, h.api) },
        )
    }

    /** 골마다 한 점입니다. 시작 스코어(0-0)는 골이 아니라 뺍니다. */
    private fun scoreChanges(m: QualityMatch): List<ScoreChangePoint> =
        m.report.comparison.scoreStates
            .map { it.name.removePrefix("score ") to it.diffSeconds }
            .filter { (score, _) -> score != "0-0" }
            .map { (score, diff) -> ScoreChangePoint(m.match, score, diff) }

    private fun QualityMatch.statsSeen(provider: PrecheckProvider): Set<String> =
        report.providers
            .getValue(provider)
            .live.statFirstSeenAt.keys

    private fun coverage(p: ProviderReport): Double? =
        p.live.statCoverageAtFinish?.let { if (it.total == 0) null else it.count.toDouble() / it.total }
}
