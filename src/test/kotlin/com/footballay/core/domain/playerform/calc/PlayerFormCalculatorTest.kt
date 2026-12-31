package com.footballay.core.domain.playerform.calc

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class PlayerFormCalculatorTest {
    private val calculator = PlayerFormCalculator(PlayerFormSettings())
    private val base = Instant.parse("2026-09-01T15:00:00Z")

    private fun app(
        fixture: Long,
        team: Long,
        player: Long,
        position: String = "M",
        minutes: Int = 90,
        rating: Double? = 7.0,
        league: Long = 1,
    ) = FormAppearance(
        fixtureId = fixture,
        kickoff = base.plus(fixture, ChronoUnit.DAYS),
        leagueId = league,
        teamId = team,
        playerId = player,
        position = position,
        minutes = minutes,
        rating = rating,
    )

    /** 팀 1 의 6경기 내내 뛰는 미드필더 세 명. 평균 평점이 다르고, 경기마다 조금씩 흔들린다. */
    private fun regulars(): List<FormAppearance> =
        (1L..6L).flatMap { f ->
            listOf(101L to 7.6, 102L to 6.8, 103L to 6.2).map { (player, rating) ->
                app(
                    f,
                    1,
                    player,
                    rating =
                        rating + wobble(f),
                )
            }
        }

    private fun wobble(fixture: Long) = if (fixture % 2 == 0L) 0.5 else -0.5

    private fun formsOf(rows: List<FormAppearance>) =
        calculator.calculate(rows).forms.associateBy { it.teamId to it.playerId }

    @Test
    @DisplayName("팀의 최근 경기가 아니라 선수가 실제로 뛴 최근 5경기를 최신순으로 쓴다")
    fun windowIsPlayersOwnLastFiveAppearances() {
        // 105 는 팀이 6경기를 더 치르기 전에만 뛰었고, 106 은 결장(0분)이 섞여 있다
        val rows =
            regulars() +
                listOf(app(-3, 1, 105), app(-2, 1, 105)) +
                (-6L..0L).map { app(it, 1, 106) } + app(1, 1, 106, minutes = 0)

        val forms = formsOf(rows)

        assertThat(forms.getValue(1L to 105L).matches.map { it.fixtureId }).containsExactly(-2L, -3L)
        assertThat(forms.getValue(1L to 105L).eligible).isTrue()
        assertThat(forms.getValue(1L to 106L).matches.map { it.fixtureId }).containsExactly(0L, -1L, -2L, -3L, -4L)
        assertThat(forms.getValue(1L to 101L).games).isEqualTo(5)
        assertThat(forms.getValue(1L to 101L).minutes).isEqualTo(450)
    }

    @Test
    @DisplayName("같은 선수라도 팀이 다르면(국가대표, 이적) 기록을 섞지 않고 따로 계산한다")
    fun separatesTeams() {
        val club = (1L..5L).map { app(it, 1, 107, rating = 6.0) }
        val national = (6L..7L).map { app(it, 9, 107, position = "F", rating = 9.0) }

        val forms = formsOf(regulars() + club + national)

        assertThat(forms.getValue(1L to 107L).avgRating).isEqualTo(6.0)
        assertThat(forms.getValue(1L to 107L).games).isEqualTo(5)
        assertThat(forms.getValue(9L to 107L).avgRating).isEqualTo(9.0)
        assertThat(forms.getValue(9L to 107L).games).isEqualTo(2)
        assertThat(forms.getValue(9L to 107L).position).isEqualTo("F")
    }

    @Test
    @DisplayName("최근 5경기는 대회마다 따로 고르고, 컵 기록은 리그 폼에 섞이지 않는다")
    fun separatesLeagues() {
        // 107: 리그 6경기 사이사이에 컵 2경기
        val league = (1L..6L).map { app(it, 1, 107, rating = 6.0) }
        val cup = listOf(app(7, 1, 107, rating = 9.0, league = 2), app(8, 1, 107, rating = 9.0, league = 2))

        val forms =
            calculator.calculate(regulars() + league + cup).forms.filter {
                it.playerId == 107L
            }.associateBy { it.leagueId }

        assertThat(forms.getValue(1).matches.map { it.fixtureId }).containsExactly(6L, 5L, 4L, 3L, 2L)
        assertThat(forms.getValue(1).avgRating).isEqualTo(6.0)
        assertThat(forms.getValue(2).matches.map { it.fixtureId }).containsExactly(8L, 7L)
        assertThat(forms.getValue(2).avgRating).isEqualTo(9.0)
    }

    @Test
    @DisplayName("다른 대회 선수가 아무리 많아도 이 대회의 점수와 비교 기준은 그대로다")
    fun otherLeagueDoesNotMoveScores() {
        val cup =
            (1L..6L).flatMap { f ->
                (301L..320L).map { app(f + 100, 50, it, rating = 4.0 + (it % 5), league = 2) }
            }
        val alone = calculator.calculate(regulars())

        val mixed = calculator.calculate(regulars() + cup)

        assertThat(mixed.forms.filter { it.leagueId == 1L }).isEqualTo(alone.forms)
        assertThat(mixed.priors.getValue(1)).isEqualTo(alone.priors.getValue(1))
        assertThat(mixed.priors.keys).containsExactly(1L, 2L)
    }

    @Test
    @DisplayName("선수 간 차이를 운과 구분할 수 없는 대회는 점수만 null 이고 평점과 경기 기록은 남는다")
    fun leagueWithoutDistinguishablePlayersHasNoScore() {
        // 컵 2경기: 세 선수 모두 한 번은 잘하고 한 번은 못했다
        val cup =
            listOf(101L to 0.2, 102L to 0.0, 103L to -0.1).flatMap { (player, level) ->
                listOf(
                    app(11, 1, player, rating = 9.0 + level, league = 2),
                    app(12, 1, player, rating = 6.0 + level, league = 2),
                )
            }

        val result = calculator.calculate(regulars() + cup)

        val (league, cupForms) = result.forms.partition { it.leagueId == 1L }
        assertThat(league.map { it.formScore }).doesNotContainNull()
        assertThat(result.priors.getValue(2).spread).isNull()
        assertThat(cupForms).hasSize(3).allSatisfy {
            assertThat(it.formScore).isNull()
            assertThat(it.adjustedRating).isNull()
            assertThat(it.eligible).isFalse()
            assertThat(it.avgRating).isBetween(7.3, 7.8)
            assertThat(it.qualifyingGames).isEqualTo(2)
            assertThat(it.matches).hasSize(2)
        }
    }

    @Test
    @DisplayName("표본이 부족한 선수는 점수가 0 이 아니라 null 이고, 짧은 출전의 고평점은 평균 쪽으로 당겨진다")
    fun cameoHasNoScore() {
        val forms = formsOf(regulars() + app(6, 1, 104, minutes = 10, rating = 10.0))

        val cameo = forms.getValue(1L to 104L)
        assertThat(cameo.eligible).isFalse()
        assertThat(cameo.formScore).isNull()
        assertThat(cameo.avgRating).isEqualTo(10.0)
        assertThat(cameo.adjustedRating).isLessThan(forms.getValue(1L to 101L).adjustedRating)
        assertThat(forms.getValue(1L to 101L).formScore).isNotNull()
    }

    @Test
    @DisplayName("20분 이상 뛰고 평점이 있는 경기만 노출 기준에 센다")
    fun qualifyingGamesNeedMinutesAndRating() {
        val rows =
            regulars() +
                listOf(app(5, 1, 108, minutes = 25), app(6, 1, 108, minutes = 15)) +
                listOf(app(5, 1, 109), app(6, 1, 109, rating = null)) +
                listOf(app(5, 1, 110, rating = null), app(6, 1, 110, rating = null))

        val forms = formsOf(rows)

        assertThat(forms.getValue(1L to 108L).games).isEqualTo(2)
        assertThat(forms.getValue(1L to 108L).qualifyingGames).isEqualTo(1)
        assertThat(forms.getValue(1L to 109L).qualifyingGames).isEqualTo(1)
        assertThat(forms.getValue(1L to 110L).adjustedRating).isNull()
        assertThat(listOf(108L, 109L, 110L).map { forms.getValue(1L to it).eligible }).containsOnly(false)
    }

    @Test
    @DisplayName("점수는 같은 포지션끼리 비교한다. 평점대가 다른 포지션도 각각 평균 50 이다")
    fun normalizesWithinPosition() {
        val forwards =
            (1L..6L).flatMap { f ->
                listOf(
                    app(f, 1, 201, position = "F", rating = 8.4 + wobble(f)),
                    app(f, 1, 202, position = "F", rating = 8.0 + wobble(f)),
                )
            }

        val forms = calculator.calculate(regulars() + forwards).forms

        forms.groupBy { it.position }.values.forEach { samePosition ->
            assertThat(samePosition.map { it.formScore!! }.average()).isCloseTo(50.0, within(0.01))
        }
        val byPlayer = forms.associateBy { it.playerId }
        assertThat(byPlayer.getValue(202).adjustedRating).isGreaterThan(byPlayer.getValue(101).adjustedRating)
        assertThat(byPlayer.getValue(202).formScore).isLessThan(byPlayer.getValue(101).formScore)
    }

    @Test
    @DisplayName("포지션은 그 팀에서 가장 오래 뛴 자리이고, 동률이면 G > D > M > F 순서다")
    fun positionIsMinutesWeightedMode() {
        val rows =
            regulars() +
                listOf(app(5, 1, 111, position = "F"), app(6, 1, 111, position = "M")) +
                listOf(app(5, 1, 112, position = "F", minutes = 90), app(6, 1, 112, position = "M", minutes = 30))

        val forms = formsOf(rows)

        assertThat(forms.getValue(1L to 111L).position).isEqualTo("M")
        assertThat(forms.getValue(1L to 112L).position).isEqualTo("F")
    }

    @Test
    @DisplayName("입력 순서가 달라도, 같은 시각 경기가 있어도 결과가 같다")
    fun isDeterministic() {
        val sameKickoff = (11L..16L).map { app(it, 1, 113).copy(kickoff = base) }
        val rows = regulars() + sameKickoff

        val forms = calculator.calculate(rows).forms

        assertThat(calculator.calculate(rows.reversed()).forms).isEqualTo(forms)
        assertThat(forms.first { it.playerId == 113L }.matches.map { it.fixtureId })
            .containsExactly(16L, 15L, 14L, 13L, 12L)
    }
}
