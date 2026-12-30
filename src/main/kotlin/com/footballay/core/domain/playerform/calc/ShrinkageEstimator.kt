package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.model.Observation
import com.footballay.core.domain.playerform.model.total
import kotlin.math.sqrt

/**
 * 비교 집단(계산에 넣은 출전 기록 전체)의 평점 사전분포입니다.
 *
 * ```
 * 축소 추정값 = (Σ rating×min/90 + μ·k) / (Σ min/90 + k)
 * ```
 *
 * [k] 는 "평균 선수의 가상 경기 수(90분 단위)"입니다. 뛴 시간이 [k] 경기만큼이면 선수 기록과 비교 집단 평균을 반씩 믿습니다.
 * [tau] 는 선수 간 실제 수준의 표준편차로, 표준점수 z = (추정값 − μ) / τ 의 분모입니다.
 */
data class RatingPrior(
    val mean: Double,
    val k: Double,
    val within: Double,
    val source: KSource,
    val players: Int,
) {
    /** k = w / τ² 를 거꾸로 풀어 k 가 경계값으로 고정된 경우에도 k 와 맞는 τ 를 씁니다. */
    val tau: Double get() = sqrt(within / k)

    fun posterior(observation: Observation): Double = (observation.amount + mean * k) / (observation.exposure + k)
}

enum class KSource {
    /** 데이터에서 추정한 값을 그대로 사용 */
    ESTIMATED,

    /** 추정값이 하한보다 작아 하한으로 고정 (선수 간 차이가 매우 큼) */
    CLAMPED_MIN,

    /** 선수 간 차이가 운에 의한 흔들림보다 작게 추정되어 상한으로 고정 (강하게 축소) */
    CLAMPED_MAX,

    /** 비교할 선수가 적거나 두 경기 이상 뛴 선수가 없어 추정하지 않고 상한 사용 */
    INSUFFICIENT_PLAYERS,
}

/**
 * 비교 집단 평균 μ 와 k 를 적률법(method of moments)으로 추정합니다.
 *
 * 선수 i 의 평균 평점 rᵢ 의 흩어짐은 "운"과 "실력 차이"가 더해진 것입니다.
 * ```
 * E[ Σ Eᵢ(rᵢ − μ)² ] ≈ (n − 1)·w + τ²·(ΣE − ΣEᵢ²/ΣE)
 *   Eᵢ: 선수 i 의 출전 시간(90분 단위)
 *   w : 90분당 같은 선수 안의 경기별 흔들림 (운)
 *   τ²: 선수 간 실제 수준의 분산 (실력 차이)
 * ```
 * 관측된 흩어짐에서 운을 빼 τ² 를 구하고, k = w / τ² 로 둡니다.
 */
object ShrinkageEstimator {
    /** 경기별 흔들림을 구할 수 없을 때 쓰는 값. 평점 경기별 표준편차 약 0.8 에 해당합니다. */
    private const val FALLBACK_WITHIN = 0.64

    /**
     * 이보다 작은 경기별 흔들림은 "구할 수 없음"으로 봅니다. 선수마다 평점이 매번 같으면 w 가 0 이 아니라
     * 부동소수 잔여값(1e-31 수준)이 되는데, 그대로 쓰면 τ 가 0 에 가까워져 모든 z 가 끝값으로 잘립니다.
     */
    private const val MIN_WITHIN = 1e-6

    fun estimate(
        observationsByPlayer: Collection<List<Observation>>,
        kMin: Double,
        kMax: Double,
        minPlayers: Int,
    ): RatingPrior {
        val players = observationsByPlayer.filter { it.total().exposure > 0 }
        val totals = players.map { it.total() }
        if (totals.isEmpty()) return RatingPrior(0.0, kMax, FALLBACK_WITHIN, KSource.INSUFFICIENT_PLAYERS, 0)

        val mean = totals.sumOf { it.amount } / totals.sumOf { it.exposure }
        val within = pooledWithinVariance(players)
        if (totals.size < minPlayers || within == null || within < MIN_WITHIN) {
            return RatingPrior(
                mean,
                kMax,
                within?.takeIf {
                    it >= MIN_WITHIN
                } ?: FALLBACK_WITHIN,
                KSource.INSUFFICIENT_PLAYERS,
                totals.size,
            )
        }
        val between = betweenVariance(totals, mean, within)
        if (between <= 0) return RatingPrior(mean, kMax, within, KSource.CLAMPED_MAX, totals.size)
        val k = within / between
        return when {
            k < kMin -> RatingPrior(mean, kMin, within, KSource.CLAMPED_MIN, totals.size)
            k > kMax -> RatingPrior(mean, kMax, within, KSource.CLAMPED_MAX, totals.size)
            else -> RatingPrior(mean, k, within, KSource.ESTIMATED, totals.size)
        }
    }

    /**
     * w = Σᵢ Σⱼ Eᵢⱼ(rᵢⱼ − r̄ᵢ)² / Σᵢ(mᵢ − 1)
     *
     * i: 선수, j: 경기, mᵢ: 선수 i 의 경기 수. 두 경기 이상 관측된 선수만 쓰고, 그런 선수가 없으면 null.
     */
    private fun pooledWithinVariance(players: List<List<Observation>>): Double? {
        var squaredDeviations = 0.0
        var degreesOfFreedom = 0
        for (matches in players.map { observations -> observations.filter { it.exposure > 0 } }) {
            if (matches.size < 2) continue
            val playerMean = matches.total().amount / matches.total().exposure
            squaredDeviations += matches.sumOf { it.exposure * square(it.amount / it.exposure - playerMean) }
            degreesOfFreedom += matches.size - 1
        }
        return if (degreesOfFreedom > 0) squaredDeviations / degreesOfFreedom else null
    }

    /** τ² = (Σ Eᵢ(rᵢ − μ)² − (n − 1)·w) / (ΣE − ΣEᵢ²/ΣE) */
    private fun betweenVariance(
        totals: List<Observation>,
        mean: Double,
        within: Double,
    ): Double {
        val totalExposure = totals.sumOf { it.exposure }
        val observedSpread = totals.sumOf { it.exposure * square(it.amount / it.exposure - mean) }
        val effectiveExposure = totalExposure - totals.sumOf { square(it.exposure) } / totalExposure
        if (effectiveExposure <= 0) return 0.0
        return (observedSpread - (totals.size - 1) * within) / effectiveExposure
    }

    private fun square(value: Double) = value * value
}
