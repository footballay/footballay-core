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

        val prior = ShrinkageEstimator.estimate(players, SIGNIFICANCE)

        assertThat(prior.mean).isCloseTo(6.8, within(0.1))
        assertThat(prior.pValue).isLessThan(0.001)
        assertThat(prior.spread!!.k).isBetween(2.5, 6.0)
        assertThat(prior.spread.tau).isCloseTo(0.4, within(0.1))
    }

    @Test
    @DisplayName("손으로 푼 예시와 같은 k, p 가 나오고, p 가 유의수준보다 크면 실력 차이를 내지 않는다")
    fun matchesHandWorkedExample() {
        // 운 0.72/3 = 0.24, 실력 차이 (4.0 − 2×0.24)/4 = 0.88, F = 4.0/0.48 = 8.33 (자유도 2, 3)
        val players = listOf(listOf(7.6, 8.4), listOf(6.6, 7.4), listOf(5.8, 6.2)).map(::fullMatches)

        val loose = ShrinkageEstimator.estimate(players, significance = 0.10)
        val strict = ShrinkageEstimator.estimate(players, significance = 0.05)

        assertThat(loose.pValue).isCloseTo(0.059578, within(1e-6))
        assertThat(loose.spread!!.k).isCloseTo(0.24 / 0.88, within(1e-9))
        assertThat(loose.spread.tau).isCloseTo(sqrt(0.88), within(1e-9))
        assertThat(strict.spread).isNull()
        assertThat(strict.pValue).isEqualTo(loose.pValue)
        assertThat(strict.mean).isCloseTo(7.0, within(1e-9))
    }

    @Test
    @DisplayName("선수 평균이 운만으로 벌어질 정도보다 덜 벌어지면 실력 차이를 내지 않는다")
    fun noSpreadWhenPlayersDoNotDiffer() {
        val prior = ShrinkageEstimator.estimate((1..20).map { fullMatches(listOf(7.0, 6.0)) }, SIGNIFICANCE)

        assertThat(prior.spread).isNull()
        assertThat(prior.pValue).isCloseTo(1.0, within(1e-9))
        assertThat(prior.mean).isCloseTo(6.5, within(1e-9))
    }

    @Test
    @DisplayName("실력이 모두 같은 대회는 경기가 적어도 유의수준만큼만 잘못 통과한다")
    fun luckOnlyLeagueRarelyPasses() {
        // 카라바오컵 규모: 285명 중 96명만 두 경기, 나머지는 한 경기
        val random = Random(11)
        val passed =
            (1..1000).count {
                val players =
                    (1..285).map { i ->
                        fullMatches(
                            List(
                                if (i <=
                                    96
                                ) {
                                    2
                                } else {
                                    1
                                },
                            ) { 6.9 + gaussian(random) * 0.7 },
                        )
                    }
                ShrinkageEstimator.estimate(players, SIGNIFICANCE).spread != null
            }

        assertThat(passed / 1000.0).isBetween(0.02, 0.08)
    }

    @Test
    @DisplayName("모두 한 경기만 뛰었거나, 선수가 한 명이거나, 평점이 매번 같으면 검정하지 않고 평균만 남긴다")
    fun keepsOnlyMeanWhenNotTestable() {
        val oneMatchEach = listOf(listOf(6.0), listOf(8.0))
        val onePlayer = listOf(listOf(6.0, 8.0))
        val neverVaries = listOf(listOf(6.0, 6.0), listOf(8.0, 8.0))

        listOf(oneMatchEach, onePlayer, neverVaries).forEach { ratings ->
            val prior = ShrinkageEstimator.estimate(ratings.map(::fullMatches), SIGNIFICANCE)

            assertThat(prior.spread).isNull()
            assertThat(prior.pValue).isNull()
            assertThat(prior.mean).isCloseTo(7.0, within(1e-9))
        }
    }

    @Test
    @DisplayName("짧게 뛴 경기의 높은 평점은 평균 쪽으로 강하게 당겨진다")
    fun shortCameoBarelyMovesTheEstimate() {
        val spread = SkillSpread(k = 4.0, tau = 0.4)

        val cameo = Observation(amount = 10.0 * (10 / 90.0), exposure = 10 / 90.0)
        val regular = Observation(amount = 7.6 * 5, exposure = 5.0)

        assertThat(spread.posterior(cameo, mean = 6.8)).isCloseTo(6.89, within(0.01))
        assertThat(spread.posterior(regular, mean = 6.8)).isCloseTo(7.24, within(0.01))
    }

    private fun fullMatches(ratings: List<Double>) = ratings.map { Observation(amount = it, exposure = 1.0) }

    private fun gaussian(random: Random): Double {
        val u = 1 - random.nextDouble()
        val v = random.nextDouble()
        return sqrt(-2 * ln(u)) * cos(2 * Math.PI * v)
    }

    private companion object {
        const val SIGNIFICANCE = 0.05
    }
}
