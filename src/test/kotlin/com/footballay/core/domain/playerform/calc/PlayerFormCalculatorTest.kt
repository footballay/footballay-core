package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.metric.PassAccuracyMetric
import com.footballay.core.domain.playerform.metric.ShotsMetric
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class PlayerFormCalculatorTest {
    private val settings = PlayerFormSettings(minPlayersForPrior = 3)
    private val calculator = PlayerFormCalculator(settings, listOf(ShotsMetric(), PassAccuracyMetric()))
    private val base = Instant.parse("2026-09-01T15:00:00Z")

    private fun app(
        fixture: Long,
        team: Long,
        player: Long,
        position: String = "M",
        minutes: Int = 90,
        rating: Double? = 7.0,
        shots: Int? = null,
        passesTotal: Int? = null,
        passesAccurate: Int? = null,
    ) = FormAppearance(
        fixtureId = fixture,
        kickoff = base.plus(fixture * 7, ChronoUnit.DAYS),
        teamId = team,
        playerId = player,
        position = position,
        minutes = minutes,
        rating = rating,
        shotsTotal = shots,
        passesTotal = passesTotal,
        passesAccurate = passesAccurate,
    )

    /** 팀 1 의 6경기 내내 뛰는 미드필더 세 명. 평점만 다르다. */
    private fun regulars(): List<FormAppearance> =
        (1L..6L).flatMap { f ->
            listOf(app(f, 1, 101, rating = 7.6), app(f, 1, 102, rating = 6.8), app(f, 1, 103, rating = 6.2))
        }

    @Test
    @DisplayName("10분 뛰고 평점 10점을 받은 선수는 꾸준히 잘한 선수를 넘지 못하고 노출 기준도 못 넘는다")
    fun cameoIsShrunkAndIneligible() {
        val forms =
            calculator.calculate(regulars() + app(6, 1, 104, minutes = 10, rating = 10.0)).forms.associateBy {
                it.playerId
            }

        assertThat(forms.getValue(104).formScore).isLessThan(forms.getValue(101).formScore)
        assertThat(forms.getValue(104).eligible).isFalse()
        assertThat(forms.getValue(101).eligible).isTrue()
    }

    @Test
    @DisplayName("최근 창은 팀의 최근 5경기라서 그 전에만 뛴 선수는 결과에 없다")
    fun windowIsTeamsLastFiveMatches() {
        val forms = calculator.calculate(regulars() + app(1, 1, 105)).forms

        assertThat(forms.map { it.playerId }).doesNotContain(105)
        assertThat(forms.first { it.playerId == 101L }.games).isEqualTo(5)
        assertThat(forms.first { it.playerId == 101L }.minutes).isEqualTo(450)
    }

    @Test
    @DisplayName("노출 기준을 넘은 같은 포지션 선수들의 점수 평균은 50 이다")
    fun eligibleScoresCenterOnFifty() {
        val forms = calculator.calculate(regulars()).forms

        assertThat(forms.map { it.formScore }.average()).isCloseTo(50.0, within(0.01))
        assertThat(forms.maxBy { it.formScore }.playerId).isEqualTo(101)
    }

    @Test
    @DisplayName("20분 이상 뛴 경기가 2경기 미만이면 노출 기준을 못 넘는다")
    fun eligibilityNeedsTwoGamesOverTwentyMinutes() {
        val rows = regulars() + app(5, 1, 106, minutes = 25) + app(6, 1, 106, minutes = 15)

        val form = calculator.calculate(rows).forms.first { it.playerId == 106L }

        assertThat(form.games).isEqualTo(2)
        assertThat(form.eligible).isFalse()
    }

    @Test
    @DisplayName("포지션은 시즌 동안 가장 많이 뛴 자리이고, 동률이면 G > D > M > F 순서다")
    fun positionIsMinutesWeightedMode() {
        val rows =
            regulars() +
                listOf(app(5, 1, 107, position = "F", minutes = 90), app(6, 1, 107, position = "M", minutes = 90)) +
                listOf(app(5, 1, 108, position = "F", minutes = 30), app(6, 1, 108, position = "M", minutes = 90))

        val forms = calculator.calculate(rows).forms.associateBy { it.playerId }

        assertThat(forms.getValue(107).position).isEqualTo("M")
        assertThat(forms.getValue(108).position).isEqualTo("M")
    }

    @Test
    @DisplayName("팀을 옮긴 선수는 마지막 기록의 팀 최근 경기로 본다")
    fun usesTeamOfLatestAppearance() {
        val teamTwo = (1L..6L).map { f -> app(f + 100, 2, 201) }
        val rows = regulars() + teamTwo + app(3, 1, 109) + app(106, 2, 109)

        val form = calculator.calculate(rows).forms.first { it.playerId == 109L }

        assertThat(form.teamId).isEqualTo(2)
        assertThat(form.games).isEqualTo(1)
    }

    @Test
    @DisplayName("비율 지표는 경기별 비율의 평균이 아니라 합끼리 나눈다")
    fun ratioStatsDivideSums() {
        val rows =
            regulars() +
                app(5, 1, 110, passesTotal = 10, passesAccurate = 9) +
                app(6, 1, 110, passesTotal = 2, passesAccurate = 1)

        val stat = calculator.calculate(rows).forms.first { it.playerId == 110L }.stats.getValue("pass_accuracy")

        assertThat(stat.total).isEqualTo(10)
        assertThat(stat.attempts).isEqualTo(12)
        assertThat(stat.ratio).isCloseTo(0.833, within(0.001))
    }

    @Test
    @DisplayName("횟수 지표는 합계, 90분당 값, 같은 포지션 백분위를 담는다")
    fun countStatsHavePer90AndPercentile() {
        val rows =
            (2L..6L).flatMap { f ->
                listOf(app(f, 1, 101, shots = 3), app(f, 1, 102, shots = 1), app(f, 1, 103, shots = 0))
            }

        val stats = calculator.calculate(rows).forms.associate { it.playerId to it.stats.getValue("shots") }

        assertThat(stats.getValue(101).total).isEqualTo(15)
        assertThat(stats.getValue(101).per90).isEqualTo(3.0)
        assertThat(stats.getValue(101).pct).isCloseTo(83.3, within(0.1))
        assertThat(stats.getValue(103).pct).isCloseTo(16.7, within(0.1))
    }
}
