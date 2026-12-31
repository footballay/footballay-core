package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.Observation
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.rounded
import com.footballay.core.domain.playerform.model.total
import kotlin.math.sqrt

/**
 * 출전 기록으로 (팀, 선수, 대회)별 폼 점수를 계산합니다. DB 나 시각에 의존하지 않는 순수 계산입니다.
 *
 * 대회마다 아래를 따로 합니다. 컵에서 만난 하부 리그 선수가 리그 점수의 기준을 바꾸지 않게 하려는 것입니다.
 *
 * 1. 최근 창: 선수가 그 팀에서 실제로 뛴 그 대회 최근 N경기. 같은 선수라도 팀이 다르면 따로 계산합니다.
 * 2. 당기기: 그 대회 기록 전체로 μ, k 를 추정하고 최근 창 평점을 μ 쪽으로 당깁니다 ([ShrinkageEstimator]).
 *    선수 간 차이를 운과 구분할 수 없는 대회면 여기서 멈추고 점수 없이 기록만 남깁니다.
 * 3. z = (추정값 − μ) / τ, ±[PlayerFormSettings.zClamp] 로 자릅니다.
 * 4. 같은 포지션의 노출 기준 통과 선수끼리 다시 표준화해 50±10 점으로 바꿉니다. 비교하는 것은 경기별 평점이 아니라
 *    선수별로 당긴 평균입니다.
 */
class PlayerFormCalculator(
    private val settings: PlayerFormSettings,
) {
    /** @property priors 대회 id 별 비교 기준 */
    data class Result(
        val forms: List<PlayerForm>,
        val priors: Map<Long, RatingPrior>,
    )

    fun calculate(appearances: List<FormAppearance>): Result {
        val byLeague =
            appearances.filter {
                it.played
            }.groupBy { it.leagueId }.toSortedMap().mapValues { calculateLeague(it.value) }
        return Result(
            forms = byLeague.values.flatMap { it.first },
            priors = byLeague.mapValues { it.value.second },
        )
    }

    private fun calculateLeague(played: List<FormAppearance>): Pair<List<PlayerForm>, RatingPrior> {
        val byTeamPlayer = played.groupBy { it.teamId to it.playerId }.values
        val prior =
            ShrinkageEstimator.estimate(
                observationsByPlayer = byTeamPlayer.map { rows -> rows.mapNotNull(::ratingObservation) },
                significance = settings.significance,
            )
        val forms =
            byTeamPlayer
                .mapNotNull { candidate(it, prior) }
                .groupBy { it.position }
                .values
                .flatMap { samePosition ->
                    val scale = positionScale(samePosition)
                    samePosition.map { it.toForm(scale) }
                }
        val bestFirst =
            compareByDescending<PlayerForm> { it.formScore ?: -1.0 }.thenBy { it.teamId }.thenBy { it.playerId }
        return forms.sortedWith(bestFirst) to prior
    }

    /** @property adjusted 당긴 평균 평점. 평점이 있는 경기가 없거나 선수끼리 비교할 수 없는 대회면 null */
    private class Candidate(
        val position: String,
        val window: List<FormAppearance>,
        val avgRating: Double?,
        val adjusted: Double?,
        val z: Double,
        val qualifyingGames: Int,
        val eligible: Boolean,
    )

    /** @param rows 한 팀에서 뛴 한 선수의 그 대회 출전 전체. 포지션을 알 수 없으면 비교할 집단이 없어 null */
    private fun candidate(
        rows: List<FormAppearance>,
        prior: RatingPrior,
    ): Candidate? {
        val position = mainPosition(rows) ?: return null
        val window = rows.sortedWith(LATEST_FIRST).take(settings.window)
        val rating = window.mapNotNull(::ratingObservation).total()
        val spread = prior.spread
        val adjusted = if (rating.exposure > 0) spread?.posterior(rating, prior.mean) else null
        val qualifyingGames = window.count { it.minutes >= settings.minMinutes && it.rating != null }
        return Candidate(
            position = position,
            window = window,
            avgRating = rating.rate,
            adjusted = adjusted,
            z =
                if (spread != null && adjusted != null) {
                    ((adjusted - prior.mean) / spread.tau).coerceIn(-settings.zClamp, settings.zClamp)
                } else {
                    0.0
                },
            qualifyingGames = qualifyingGames,
            eligible = adjusted != null && qualifyingGames >= settings.minGames,
        )
    }

    private fun Candidate.toForm(scale: Scale) =
        PlayerForm(
            teamId = window.first().teamId,
            playerId = window.first().playerId,
            leagueId = window.first().leagueId,
            position = position,
            formScore =
                if (eligible) {
                    (AVERAGE + SPREAD * (z - scale.mean) / scale.sd).coerceIn(0.0, 100.0).rounded(2)
                } else {
                    null
                },
            avgRating = avgRating?.rounded(3),
            adjustedRating = adjusted?.rounded(3),
            qualifyingGames = qualifyingGames,
            eligible = eligible,
            matches = window,
        )

    /** 가장 오래 뛴 포지션. 동률이면 G > D > M > F 순서로 고릅니다. */
    private fun mainPosition(rows: List<FormAppearance>): String? =
        rows
            .mapNotNull { row ->
                row.position?.trim()?.uppercase()?.takeIf { it in POSITIONS }?.let { it to row.minutes }
            }.groupBy({ it.first }, { it.second })
            .mapValues { (_, minutes) -> minutes.sum() }
            .maxWithOrNull(
                compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { POSITIONS.indexOf(it.key) },
            )?.key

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

    companion object {
        const val AVERAGE = 50.0
        const val SPREAD = 10.0
        val POSITIONS = listOf("G", "D", "M", "F")
        private const val EPSILON = 1e-9

        /** 같은 시각 경기가 있어도 순서가 매번 같도록 경기 id 까지 봅니다. */
        private val LATEST_FIRST =
            compareByDescending<FormAppearance> { it.kickoff }.thenByDescending { it.fixtureId }

        private fun ratingObservation(appearance: FormAppearance): Observation? =
            Observation.ofRating(appearance.rating, appearance.minutes)
    }
}
