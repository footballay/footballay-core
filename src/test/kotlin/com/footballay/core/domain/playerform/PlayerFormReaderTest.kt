package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormMatch
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormDetail
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.RecentFixture
import com.footballay.core.domain.playerform.port.RecentMatch
import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.TeamPlayerForm
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.given
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import java.time.Instant

class PlayerFormReaderTest {
    private val fixtures = mock<FixtureContextPort>()
    private val names = mock<CoreNameLookupPort>()
    private val squads = mock<SquadPort>()
    private val store = mock<PlayerFormStore>()
    private val reader = PlayerFormReader(fixtures, names, squads, store)

    private fun member(
        team: Long,
        id: Long,
        uid: String,
    ) = SquadMember(team, id, uid, uid)

    private fun form(
        team: Long,
        player: Long,
        score: Double?,
        matches: List<FormMatch> = listOf(FormMatch("f$player", 90, MatchStats(shots = 1))),
    ) = TeamPlayerForm(team, player, FormSummary("M", score, 7.0, 7.0, 3, 3, 200, score != null), matches)

    private fun givenFixture() {
        given(fixtures.find("fx"))
            .willReturn(FixtureContext("fx", null, CoreRef(1, "h", "Home"), CoreRef(2, "a", "Away")))
    }

    @Test
    @DisplayName("현재 선수단에 폼을 붙여 점수순으로 놓는다. 표본 부족과 폼 없는 선수는 뒤에 남고, 떠난 선수의 폼은 빠진다")
    fun mergesSquadWithForms() {
        givenFixture()
        given(squads.findMembers(listOf(1L, 2L))).willReturn(
            listOf(
                member(1, 10, "none"),
                member(1, 11, "short"),
                member(1, 12, "good"),
                member(1, 13, "best"),
                member(1, 14, "zero"),
                member(2, 12, "good"),
            ),
        )
        given(store.findByTeams(listOf(1L, 2L))).willReturn(
            listOf(form(1, 11, null), form(1, 12, 60.0), form(1, 13, 70.0), form(1, 14, 0.0), form(1, 99, 90.0)),
        )

        val forms = (reader.findForFixture("fx") as DomainResult.Success).value

        assertThat(forms.home!!.players.map { it.playerUid }).containsExactly("best", "good", "zero", "short", "none")
        // 같은 선수라도 다른 팀에서의 폼은 붙지 않는다
        assertThat(forms.away!!.players.single().form).isNull()
    }

    @Test
    @DisplayName("선수별 합산 통계와 최근 경기 uid 를 함께 주고, 포트는 선수 수와 상관없이 한 번씩만 부른다")
    fun attachesEvidence() {
        givenFixture()
        given(squads.findMembers(any())).willReturn(listOf(member(1, 10, "p"), member(1, 11, "none")))
        val matches =
            listOf(
                FormMatch("f2", 90, MatchStats(shots = 3)),
                FormMatch(null, 45, MatchStats(shots = 1)),
                FormMatch("f1", 45, MatchStats(goals = 1)),
            )
        given(store.findByTeams(any())).willReturn(listOf(form(1, 10, 55.0, matches)))

        val (player, none) = (reader.findForFixture("fx") as DomainResult.Success).value.home!!.players

        assertThat(player.recentStats!!.shots!!.total).isEqualTo(4)
        assertThat(player.recentStats.goals!!.per90).isEqualTo(0.5)
        assertThat(player.recentFixtureUids).containsExactly("f2", "f1")
        assertThat(none.recentStats).isNull()
        assertThat(none.recentFixtureUids).isEmpty()
        verify(squads, times(1)).findMembers(any())
        verify(store, times(1)).findByTeams(any())
    }

    @Test
    @DisplayName("팀 하나만 조회해도 경기 조회의 한쪽 팀과 같은 결과다")
    fun findsSingleTeam() {
        givenFixture()
        given(names.findTeam("h")).willReturn(CoreRef(1, "h", "Home"))
        given(squads.findMembers(any())).willReturn(listOf(member(1, 10, "p"), member(1, 11, "none")))
        given(store.findByTeams(any())).willReturn(listOf(form(1, 10, 55.0)))

        val team = (reader.findForTeam("h") as DomainResult.Success).value

        assertThat(team.players.map { it.playerUid }).containsExactly("p", "none")
        assertThat(team).isEqualTo((reader.findForFixture("fx") as DomainResult.Success).value.home)
    }

    @Test
    @DisplayName("선수 조회는 팀별 폼을 섞지 않고 가장 최근에 뛴 팀부터 준다")
    fun findsPlayerFormsPerTeam() {
        fun detail(
            team: Long,
            uid: String,
            kickoff: String?,
            shots: Int,
        ) = PlayerFormDetail(
            CoreRef(team, uid, uid),
            form(team, 10, 50.0).form,
            listOf(
                RecentMatch(
                    kickoff?.let { RecentFixture("f-$uid", Instant.parse(it), null, null, null, null, null) },
                    90,
                    7.0,
                    MatchStats(shots = shots),
                ),
            ),
        )
        given(names.findPlayer("p")).willReturn(CoreRef(10, "p", "Player"))
        given(store.findByPlayer(10)).willReturn(
            listOf(
                detail(3, "deleted", null, 9),
                detail(1, "club", "2026-10-01T00:00:00Z", 1),
                detail(2, "national", "2026-10-10T00:00:00Z", 2),
            ),
        )

        val forms = (reader.findForPlayer("p") as DomainResult.Success).value.forms

        assertThat(forms.map { it.detail.team.uid }).containsExactly("national", "club", "deleted")
        assertThat(forms.map { it.recentStats.shots!!.total }).containsExactly(2, 1, 9)
    }

    @Test
    @DisplayName("없는 경기·팀·선수는 NotFound 이고, 뛴 기록이 없는 선수는 빈 목록이다")
    fun notFound() {
        given(names.findPlayer("idle")).willReturn(CoreRef(10, "idle", "Idle"))
        given(store.findByPlayer(10)).willReturn(emptyList())

        listOf(reader.findForFixture("x"), reader.findForTeam("x"), reader.findForPlayer("x")).forEach {
            assertThat((it as DomainResult.Fail).error).isInstanceOf(DomainFail.NotFound::class.java)
        }
        assertThat((reader.findForPlayer("idle") as DomainResult.Success).value.forms).isEmpty()
    }
}
