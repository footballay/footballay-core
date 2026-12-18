package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.metric.FormMetric
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.MetricStat
import com.footballay.core.domain.playerform.model.Observation
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.total
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 리그 시즌 출전 기록으로 선수별 폼 점수와 최근 스탯을 계산합니다. DB 나 시각에 의존하지 않는 순수 계산입니다.
 *
 * 1. 최근 창: 선수의 팀(가장 최근 기록의 팀)의 최근 N경기. 모든 선수를 같은 기간으로 비교합니다.
 * 2. 당기기: 리그 시즌 전체 평점으로 μ, k 를 추정하고 최근 창 평점을 μ 쪽으로 당깁니다 ([ShrinkageEstimator]).
 * 3. z = (추정값 − μ) / τ, ±[PlayerFormSettings.zClamp] 로 자릅니다.
 * 4. 같은 포지션의 노출 기준 통과 선수끼리 다시 표준화해 50±10 점으로 바꿉니다.
 * 5. 지표별 최근 창 합계·90분당·비율과, 같은 포지션 안 백분위를 붙입니다.
 */
class PlayerFormCalculator(
    private val settings: PlayerFormSettings,
    private val metrics: List<FormMetric>,
) {
    data class Result(
        val forms: List<PlayerForm>,
        val prior: RatingPrior,
    )

    fun calculate(appearances: List<FormAppearance>): Result {
        val prior =
            ShrinkageEstimator.estimate(
                observationsByPlayer =
                    appearances.groupBy { it.playerId }.values.map { rows ->
                        rows.mapNotNull(::ratingObservation)
                    },
                kMin = settings.kMin,
                kMax = settings.kMax,
                minPlayers = settings.minPlayersForPrior,
            )
        val candidates = candidates(appearances, prior)
        val forms =
            candidates.groupBy { it.position }.values.flatMap { samePosition ->
                val scale = positionScale(samePosition)
                val stats = statsOf(samePosition)
                samePosition.map { candidate ->
                    PlayerForm(
                        playerId = candidate.playerId,
                        teamId = candidate.teamId,
                        position = candidate.position,
                        formScore =
                            round(
                                (AVERAGE + SPREAD * (candidate.z - scale.mean) / scale.sd).coerceIn(0.0, 100.0),
                                2,
                            ),
                        avgRating = candidate.ratingTotal.rate?.let { round(it, 2) },
                        games = candidate.window.size,
                        minutes = candidate.window.sumOf { it.minutes },
                        eligible = candidate.eligible,
                        stats = stats.getValue(candidate.playerId),
                    )
                }
            }
        return Result(forms.sortedByDescending { it.formScore }, prior)
    }

    private class Candidate(
        val playerId: Long,
        val teamId: Long,
        val position: String,
        val window: List<FormAppearance>,
        val ratingTotal: Observation,
        val z: Double,
        val eligible: Boolean,
    )

    /** 최근 창에서 한 번이라도 뛰었고 포지션을 알 수 있는 선수 */
    private fun candidates(
        appearances: List<FormAppearance>,
        prior: RatingPrior,
    ): List<Candidate> {
        val windowByTeam = recentFixturesByTeam(appearances)
        return appearances.groupBy { it.playerId }.mapNotNull { (playerId, season) ->
            val teamId = season.maxWith(LATEST).teamId
            val fixtures = windowByTeam[teamId].orEmpty()
            val window = season.filter { it.teamId == teamId && it.fixtureId in fixtures && it.played }
            val position = seasonPosition(season)
            if (window.isEmpty() || position == null) return@mapNotNull null

            val ratingTotal = window.mapNotNull(::ratingObservation).total()
            val z =
                (
                    (
                        prior.posterior(
                            ratingTotal,
                        ) - prior.mean
                    ) / prior.tau
                ).coerceIn(-settings.zClamp, settings.zClamp)
            Candidate(
                playerId = playerId,
                teamId = teamId,
                position = position,
                window = window,
                ratingTotal = ratingTotal,
                z = z,
                eligible = window.count { it.minutes >= settings.minMinutes } >= settings.minGames,
            )
        }
    }

    /** 팀별 최근 N경기. 그 팀 선수가 한 명이라도 기록된 경기를 그 팀의 경기로 봅니다. */
    private fun recentFixturesByTeam(appearances: List<FormAppearance>): Map<Long, Set<Long>> =
        appearances.groupBy { it.teamId }.mapValues { (_, rows) ->
            rows
                .distinctBy { it.fixtureId }
                .sortedWith(LATEST.reversed())
                .take(settings.window)
                .map { it.fixtureId }
                .toSet()
        }

    /** 시즌 동안 가장 많이 뛴 포지션. 동률이면 G > D > M > F 순서로 고릅니다. */
    private fun seasonPosition(season: List<FormAppearance>): String? =
        season
            .filter { it.played }
            .mapNotNull { row ->
                row.position?.trim()?.uppercase()?.takeIf { it in POSITIONS }?.let { it to row.minutes }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, minutes) -> minutes.sum() }
            .maxWithOrNull(
                compareBy<Map.Entry<String, Int>> {
                    it.value
                }.thenByDescending { POSITIONS.indexOf(it.key) },
            )
            ?.key

    private data class Scale(
        val mean: Double,
        val sd: Double,
    )

    /** 같은 포지션의 노출 기준 통과 선수 z 의 평균과 표준편차. 두 명 미만이거나 차이가 없으면 표준화하지 않습니다. */
    private fun positionScale(samePosition: List<Candidate>): Scale {
        val zs = samePosition.filter { it.eligible }.map { it.z }
        if (zs.size < 2) return Scale(0.0, 1.0)
        val mean = zs.average()
        val sd = sqrt(zs.sumOf { (it - mean) * (it - mean) } / zs.size)
        return if (sd > EPSILON) Scale(mean, sd) else Scale(0.0, 1.0)
    }

    /** 선수 → 지표 키 → 요약. 백분위는 같은 포지션의 노출 기준 통과 선수끼리 비교합니다. */
    private fun statsOf(samePosition: List<Candidate>): Map<Long, Map<String, MetricStat>> {
        val totals =
            metrics.associateWith { metric ->
                samePosition.associate { candidate ->
                    candidate.playerId to candidate.window.mapNotNull(metric::observe).total()
                }
            }
        val eligibleIds = samePosition.filter { it.eligible }.map { it.playerId }.toSet()
        val populations =
            totals.mapValues { (metric, byPlayer) ->
                byPlayer.filterKeys { it in eligibleIds }.values.mapNotNull { comparable(metric, it) }
            }
        return samePosition.associate { candidate ->
            candidate.playerId to
                metrics.associate { metric ->
                    val total = totals.getValue(metric).getValue(candidate.playerId)
                    val value = comparable(metric, total)
                    val population = populations.getValue(metric)
                    val pct =
                        if (value == null ||
                            population.isEmpty()
                        ) {
                            null
                        } else {
                            percentile(value, population, metric.lowerIsBetter)
                        }
                    metric.key to metricStat(metric, total, pct)
                }
        }
    }

    /** 비교에 쓰는 값: 횟수 지표는 90분당, 비율 지표는 성공률 */
    private fun comparable(
        metric: FormMetric,
        total: Observation,
    ): Double? =
        when (metric.kind) {
            FormMetric.Kind.COUNT -> total.rate?.let { it * 90 }
            FormMetric.Kind.RATIO -> total.rate
        }

    private fun metricStat(
        metric: FormMetric,
        total: Observation,
        pct: Double?,
    ): MetricStat =
        when (metric.kind) {
            FormMetric.Kind.COUNT ->
                MetricStat(
                    total = total.amount.roundToInt(),
                    per90 = total.rate?.let { round(it * 90, 2) },
                    pct = pct?.let { round(it, 1) },
                )
            FormMetric.Kind.RATIO ->
                MetricStat(
                    total = total.amount.roundToInt(),
                    attempts = total.exposure.roundToInt(),
                    ratio = total.rate?.let { round(it, 3) },
                    pct = pct?.let { round(it, 1) },
                )
        }

    companion object {
        const val AVERAGE = 50.0
        const val SPREAD = 10.0
        val POSITIONS = listOf("G", "D", "M", "F")
        private const val EPSILON = 1e-9
        private val LATEST = compareBy<FormAppearance> { it.kickoff }.thenBy { it.fixtureId }

        /** 평점 관측값: amount = rating × 분/90, exposure = 분/90. 뛰지 않았거나 평점이 없으면 null */
        fun ratingObservation(appearance: FormAppearance): Observation? {
            val rating = appearance.rating ?: return null
            if (!appearance.played) return null
            val games = appearance.minutes / 90.0
            return Observation(rating * games, games)
        }

        /** (나보다 나쁜 선수 수 + 나와 같은 선수 수 / 2) / 전체 × 100 */
        fun percentile(
            value: Double,
            population: Collection<Double>,
            lowerIsBetter: Boolean,
        ): Double {
            val worse = population.count { if (lowerIsBetter) it > value + EPSILON else it < value - EPSILON }
            val tied = population.count { abs(it - value) <= EPSILON }
            return (worse + tied / 2.0) / population.size * 100.0
        }

        private fun round(
            value: Double,
            digits: Int,
        ): Double {
            var scale = 1.0
            repeat(digits) { scale *= 10 }
            return Math.round(value * scale) / scale
        }
    }
}
