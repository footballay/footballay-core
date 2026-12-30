package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormMatch
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.TeamPlayerForm
import com.footballay.core.domain.playerform.port.TeamRef
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.given
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class PlayerFormReaderTest {
    private val fixtures = mock<FixtureContextPort>()
    private val squads = mock<SquadPort>()
    private val store = mock<PlayerFormStore>()
    private val reader = PlayerFormReader(fixtures, squads, store)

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
            .willReturn(FixtureContext("fx", null, TeamRef(1, "h", "Home"), TeamRef(2, "a", "Away")))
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
    @DisplayName("없는 경기와 계산된 적 없는 선수는 NotFound")
    fun notFound() {
        whenever(fixtures.find("x")).thenReturn(null)

        assertThat(
            (reader.findForFixture("x") as DomainResult.Fail).error,
        ).isInstanceOf(DomainFail.NotFound::class.java)
        assertThat(
            (reader.findForPlayer("t", "p") as DomainResult.Fail).error,
        ).isInstanceOf(DomainFail.NotFound::class.java)
    }
}
