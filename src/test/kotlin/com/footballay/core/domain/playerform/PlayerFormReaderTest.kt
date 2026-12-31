package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.RecentFixture
import com.footballay.core.domain.playerform.port.RecentMatch
import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.StoredForm
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.given
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import java.time.Instant
import java.time.temporal.ChronoUnit

class PlayerFormReaderTest {
    private val fixtures = mock<FixtureContextPort>()
    private val names = mock<CoreNameLookupPort>()
    private val squads = mock<SquadPort>()
    private val store = mock<PlayerFormStore>()
    private val reader = PlayerFormReader(fixtures, names, squads, store, PlayerFormSettings(window = 5))

    private val home = CoreRef(1, "h", "Home")
    private val away = CoreRef(2, "a", "Away")
    private val epl = CoreRef(100, "epl", "EPL")
    private val cup = CoreRef(200, "cup", "Cup")

    private fun member(
        team: Long,
        id: Long,
        uid: String,
    ) = SquadMember(team, id, uid, uid)

    /** 10월 [day]일 경기. null 이면 core 에서 삭제된 경기 */
    private fun match(
        day: Int?,
        minutes: Int = 90,
        rating: Double? = 7.0,
        stats: MatchStats = MatchStats(shots = 1),
    ) = RecentMatch(
        fixture =
            day?.let {
                RecentFixture(
                    "f$it",
                    Instant.parse("2026-10-01T00:00:00Z").plus(it.toLong(), ChronoUnit.DAYS),
                    null,
                    null,
                    null,
                    null,
                )
            },
        minutes = minutes,
        rating = rating,
        stats = stats,
    )

    private fun form(
        team: CoreRef,
        player: Long,
        league: CoreRef,
        vararg matches: RecentMatch,
    ) = StoredForm(team, player, league, FormSummary("M", 50.0, 7.0, 7.0, 3, 3, 200, true), matches.toList())

    private fun givenFixture() {
        given(fixtures.find("fx")).willReturn(FixtureContext("fx", null, home, away))
    }

    private fun fixtureForms() = (reader.findForFixture("fx") as DomainResult.Success).value

    @Test
    @DisplayName("현재 선수단 전원을 이름순으로 놓고 그 팀에서의 폼을 붙인다. 폼 없는 선수는 남고, 떠난 선수의 폼은 빠진다")
    fun mergesSquadWithForms() {
        givenFixture()
        given(squads.findMembers(listOf(1L, 2L)))
            .willReturn(listOf(member(1, 11, "b"), member(1, 10, "a"), member(2, 11, "b")))
        given(store.findByTeams(listOf(1L, 2L)))
            .willReturn(listOf(form(home, 11, epl, match(1)), form(home, 99, epl, match(1))))

        val forms = fixtureForms()

        assertThat(forms.home!!.players.map { it.playerUid }).containsExactly("a", "b")
        assertThat(forms.home!!.players[0].overall).isNull()
        assertThat(forms.home!!.players[0].forms).isEmpty()
        assertThat(forms.home!!.players[1].forms).hasSize(1)
        // 같은 선수라도 다른 팀에서의 폼은 붙지 않는다
        assertThat(forms.away!!.players.single().forms).isEmpty()
        verify(squads, times(1)).findMembers(any())
        verify(store, times(1)).findByTeams(any())
    }

    @Test
    @DisplayName("대회별 폼은 섞지 않고, 전체 기록은 대회를 가리지 않은 최근 5경기로 낸다")
    fun keepsLeaguesApartAndMergesOverall() {
        givenFixture()
        given(squads.findMembers(any())).willReturn(listOf(member(1, 10, "p")))
        given(store.findByTeams(any())).willReturn(
            listOf(
                form(home, 10, epl, match(9), match(7), match(5), match(3), match(1)),
                form(
                    home,
                    10,
                    cup,
                    match(10, rating = 9.0, stats = MatchStats(goals = 2)),
                    match(4, minutes = 45, rating = 9.0, stats = MatchStats(goals = 1)),
                ),
            ),
        )

        val player = fixtureForms().home!!.players.single()

        assertThat(player.forms.map { it.league }).containsExactly(cup, epl)
        assertThat(player.forms.map { it.recentStats.goals!!.total }).containsExactly(3, 0)
        assertThat(player.forms.map { it.recentStats.shots!!.total }).containsExactly(0, 5)
        val overall = player.overall!!
        assertThat(overall.matches.map { it.fixture!!.fixtureUid }).containsExactly("f10", "f9", "f7", "f5", "f4")
        assertThat(overall.games).isEqualTo(5)
        assertThat(overall.minutes).isEqualTo(405)
        // 출전 시간 가중 평균: (9×90 + 7×90×3 + 9×45) / 405
        assertThat(overall.avgRating).isEqualTo(7.667)
        assertThat(overall.recentStats.goals!!.total).isEqualTo(3)
    }

    @Test
    @DisplayName("삭제된 경기는 날짜를 몰라 전체 기록에서 맨 뒤로 간다")
    fun deletedFixtureGoesLastInOverall() {
        givenFixture()
        given(squads.findMembers(any())).willReturn(listOf(member(1, 10, "p")))
        given(store.findByTeams(any()))
            .willReturn(listOf(form(home, 10, epl, match(null), match(2)), form(home, 10, cup, match(3))))

        val overall = fixtureForms().home!!.players.single().overall!!

        assertThat(overall.matches.map { it.fixture?.fixtureUid }).containsExactly("f3", "f2", null)
    }

    @Test
    @DisplayName("팀 하나만 조회해도 경기 조회의 한쪽 팀과 같은 결과다")
    fun findsSingleTeam() {
        givenFixture()
        given(names.findTeam("h")).willReturn(home)
        given(squads.findMembers(any())).willReturn(listOf(member(1, 10, "p"), member(1, 11, "none")))
        given(store.findByTeams(any())).willReturn(listOf(form(home, 10, epl, match(1))))

        val team = (reader.findForTeam("h") as DomainResult.Success).value

        assertThat(team.players).hasSize(2)
        assertThat(team).isEqualTo(fixtureForms().home)
    }

    @Test
    @DisplayName("선수 조회는 팀끼리 섞지 않고 가장 최근에 뛴 팀부터 준다")
    fun findsPlayerFormsPerTeam() {
        val national = CoreRef(3, "n", "National")
        given(names.findPlayer("p")).willReturn(CoreRef(10, "p", "Player"))
        given(store.findByPlayer(10)).willReturn(
            listOf(
                form(away, 10, epl, match(null)),
                form(home, 10, epl, match(1)),
                form(home, 10, cup, match(2)),
                form(national, 10, cup, match(9)),
            ),
        )

        val teams = (reader.findForPlayer("p") as DomainResult.Success).value.teams

        assertThat(teams.map { it.team }).containsExactly(national, home, away)
        assertThat(teams[1].overall.games).isEqualTo(2)
        assertThat(teams[1].forms.map { it.league }).containsExactly(cup, epl)
    }

    @Test
    @DisplayName("없는 경기·팀·선수는 NotFound 이고, 뛴 기록이 없는 선수는 빈 목록이다")
    fun notFound() {
        given(names.findPlayer("idle")).willReturn(CoreRef(10, "idle", "Idle"))
        given(store.findByPlayer(10)).willReturn(emptyList())

        listOf(reader.findForFixture("x"), reader.findForTeam("x"), reader.findForPlayer("x")).forEach {
            assertThat((it as DomainResult.Fail).error).isInstanceOf(DomainFail.NotFound::class.java)
        }
        assertThat((reader.findForPlayer("idle") as DomainResult.Success).value.teams).isEmpty()
    }
}
