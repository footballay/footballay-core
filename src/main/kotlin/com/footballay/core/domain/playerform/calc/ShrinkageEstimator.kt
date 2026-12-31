package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.model.Observation
import com.footballay.core.domain.playerform.model.total
import org.apache.commons.math3.distribution.FDistribution
import kotlin.math.sqrt

/**
 * 비교 집단(한 대회의 출전 기록 전체)의 평점 사전분포입니다.
 *
 * @property mean 대회 평균 평점 μ
 * @property spread 선수 간 실력 차이. 운만으로도 설명되는 흩어짐이거나 추정할 기록이 부족하면 null 이고,
 *   이때는 선수끼리 비교할 근거가 없어 그 대회의 점수를 내지 않습니다.
 * @property pValue 실력이 모두 같은데도 선수 평균이 이만큼 벌어질 확률. 추정할 기록이 부족하면 null
 */
data class RatingPrior(
    val mean: Double,
    val spread: SkillSpread?,
    val pValue: Double?,
    val players: Int,
)

/**
 * 선수 간 실력 차이와, 그에 맞춰 선수 기록을 얼마나 믿을지입니다.
 *
 * ```
 * 축소 추정값 = (Σ rating×min/90 + μ·k) / (Σ min/90 + k)
 * ```
 *
 * @property k "평균 선수의 가상 경기 수(90분 단위)". 뛴 시간이 [k] 경기만큼이면 선수 기록과 대회 평균을 반씩 믿습니다.
 * @property tau 선수 간 실제 수준의 표준편차. 표준점수 z = (추정값 − μ) / τ 의 분모입니다.
 */
data class SkillSpread(
    val k: Double,
    val tau: Double,
) {
    fun posterior(
        observation: Observation,
        mean: Double,
    ): Double = (observation.amount + mean * k) / (observation.exposure + k)
}

/**
 * 대회 평균 μ 와 선수 간 실력 차이를 변량효과 모형(뷜만-스트라우프)의 적률법으로 추정합니다.
 *
 * 선수 i 의 평균 평점 rᵢ 의 흩어짐은 "운"과 "실력 차이"가 더해진 것입니다.
 * ```
 * E[ Σ Eᵢ(rᵢ − μ)² ] ≈ (n − 1)·w + τ²·(ΣE − ΣEᵢ²/ΣE)
 *   Eᵢ: 선수 i 의 출전 시간(90분 단위)
 *   w : 90분당 같은 선수 안의 경기별 흔들림 (운)
 *   τ²: 선수 간 실제 수준의 분산 (실력 차이)
 * ```
 * 먼저 관측된 흩어짐이 운만으로 나올 만한지 F 검정으로 봅니다. 그렇다면 실력 차이를 내지 않습니다.
 * 아니면 관측된 흩어짐에서 운을 빼 τ² 를 구하고, k = w / τ² 로 둡니다.
 */
object ShrinkageEstimator {
    /** 경기별 흔들림이 이보다 작으면 0 으로 봅니다. 평점이 매번 같으면 부동소수 잔여값(1e-31 수준)만 남습니다. */
    private const val MIN_WITHIN = 1e-6

    /** @param significance F 검정 유의수준. 실력 차이가 없는 대회에 점수를 잘못 낼 확률입니다. */
    fun estimate(
        observationsByPlayer: Collection<List<Observation>>,
        significance: Double,
    ): RatingPrior {
        val players =
            observationsByPlayer
                .map { observations -> observations.filter { it.exposure > 0 } }
                .filter { it.isNotEmpty() }
        if (players.isEmpty()) return RatingPrior(mean = 0.0, spread = null, pValue = null, players = 0)

        val totals = players.map { it.total() }
        val mean = totals.sumOf { it.amount } / totals.sumOf { it.exposure }
        val playerFreedom = players.size - 1
        val matchFreedom = players.sumOf { it.size - 1 }
        if (playerFreedom < 1 || matchFreedom < 1) return RatingPrior(mean, null, null, players.size)

        val within = withinSquares(players) / matchFreedom
        if (within < MIN_WITHIN) return RatingPrior(mean, null, null, players.size)

        val observed = totals.sumOf { it.exposure * square(it.amount / it.exposure - mean) }
        val byLuck = playerFreedom * within
        val pValue = pValue(observed / byLuck, playerFreedom, matchFreedom)
        val spread =
            if (observed > byLuck && pValue < significance) {
                val between = (observed - byLuck) / effectiveExposure(totals)
                SkillSpread(k = within / between, tau = sqrt(between))
            } else {
                null
            }
        return RatingPrior(mean, spread, pValue, players.size)
    }

    /** Σᵢ Σⱼ Eᵢⱼ(rᵢⱼ − r̄ᵢ)². i: 선수, j: 경기. 한 경기만 뛴 선수는 0 을 더합니다. */
    private fun withinSquares(players: List<List<Observation>>): Double =
        players.sumOf { matches ->
            val playerMean = matches.total().let { it.amount / it.exposure }
            matches.sumOf { it.exposure * square(it.amount / it.exposure - playerMean) }
        }

    /** ΣE − ΣEᵢ²/ΣE. 두 명 이상이면 늘 0 보다 큽니다. */
    private fun effectiveExposure(totals: List<Observation>): Double {
        val total = totals.sumOf { it.exposure }
        return total - totals.sumOf { square(it.exposure) } / total
    }

    /** 실력이 모두 같을 때 F 가 [f] 이상일 확률 */
    private fun pValue(
        f: Double,
        playerFreedom: Int,
        matchFreedom: Int,
    ): Double = 1 - FDistribution(null, playerFreedom.toDouble(), matchFreedom.toDouble()).cumulativeProbability(f)

    private fun square(value: Double) = value * value
}
