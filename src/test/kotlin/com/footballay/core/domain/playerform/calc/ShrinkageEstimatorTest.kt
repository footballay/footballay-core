package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.model.Observation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

class ShrinkageEstimatorTest {
    @Test
    @DisplayName("선수 간 수준 차이와 경기별 흔들림으로 k 를 추정한다")
    fun estimatesKFromMatchToMatchSpread() {
        // 선수 간 실제 수준 차이(표준편차 0.4)와 경기별 흔들림(표준편차 0.8)이 있으면 k ≈ 0.64 / 0.16 = 4경기
        val random = Random(7)
        val players =
            (1..300).map {
                val level = 6.8 + gaussian(random) * 0.4
                (1..20).map { Observation(amount = level + gaussian(random) * 0.8, exposure = 1.0) }
            }

        val prior = ShrinkageEstimator.estimate(players, kMin = 1.0, kMax = 40.0, minPlayers = 10)

        assertThat(prior.source).isEqualTo(KSource.ESTIMATED)
        assertThat(prior.mean).isCloseTo(6.8, within(0.1))
        assertThat(prior.k).isBetween(2.5, 6.0)
        assertThat(prior.tau).isCloseTo(0.4, within(0.1))
    }

    @Test
    @DisplayName("선수 간 차이가 없으면 k 를 상한으로 고정한다")
    fun clampsToMaxWhenPlayersDoNotDiffer() {
        val players = (1..20).map { listOf(Observation(7.0, 1.0), Observation(6.0, 1.0)) }

        val prior = ShrinkageEstimator.estimate(players, kMin = 1.0, kMax = 40.0, minPlayers = 10)

        assertThat(prior.source).isEqualTo(KSource.CLAMPED_MAX)
        assertThat(prior.k).isEqualTo(40.0)
        assertThat(prior.mean).isCloseTo(6.5, within(1e-9))
    }

    @Test
    @DisplayName("선수마다 평점이 매번 같아 경기별 흔들림이 0 이면 기본값을 써서 τ 가 0 으로 무너지지 않는다")
    fun fallsBackWhenWithinVarianceVanishes() {
        val players = listOf(7.6, 6.8, 6.2, 7.1).map { rating -> (1..6).map { Observation(rating * 1.0, 1.0) } }

        val prior = ShrinkageEstimator.estimate(players, kMin = 1.0, kMax = 40.0, minPlayers = 3)

        assertThat(prior.source).isEqualTo(KSource.INSUFFICIENT_PLAYERS)
        assertThat(prior.k).isEqualTo(40.0)
        assertThat(prior.tau).isGreaterThan(0.1)
    }

    @Test
    @DisplayName("선수가 적으면 추정하지 않고 상한을 쓰되 평균은 유지한다")
    fun usesMaxKWithFewPlayersButKeepsMean() {
        val players = listOf(listOf(Observation(6.0, 1.0)), listOf(Observation(8.0, 1.0)))

        val prior = ShrinkageEstimator.estimate(players, kMin = 1.0, kMax = 40.0, minPlayers = 10)

        assertThat(prior.source).isEqualTo(KSource.INSUFFICIENT_PLAYERS)
        assertThat(prior.mean).isCloseTo(7.0, within(1e-9))
        assertThat(prior.tau).isGreaterThan(0.0)
    }

    @Test
    @DisplayName("짧게 뛴 경기의 높은 평점은 평균 쪽으로 강하게 당겨진다")
    fun shortCameoBarelyMovesTheEstimate() {
        val prior = RatingPrior(mean = 6.8, k = 4.0, within = 0.64, source = KSource.ESTIMATED, players = 100)

        val cameo = Observation(amount = 10.0 * (10 / 90.0), exposure = 10 / 90.0)
        val regular = Observation(amount = 7.6 * 5, exposure = 5.0)

        assertThat(prior.posterior(cameo)).isCloseTo(6.89, within(0.01))
        assertThat(prior.posterior(regular)).isCloseTo(7.24, within(0.01))
    }

    private fun gaussian(random: Random): Double {
        val u = 1 - random.nextDouble()
        val v = random.nextDouble()
        return sqrt(-2 * ln(u)) * cos(2 * Math.PI * v)
    }
}
