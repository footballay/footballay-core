package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.SquadPlayer
import com.footballay.core.domain.playerform.port.TeamRef
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.given
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

class PlayerFormReaderTest {
    private val fixtures = mock<FixtureContextPort>()
    private val store = mock<PlayerFormStore>()
    private val reader = PlayerFormReader(fixtures, store)

    private fun player(
        team: Long,
        uid: String,
        score: Double? = null,
        hasForm: Boolean = true,
    ) = SquadPlayer(
        teamId = team,
        playerUid = uid,
        playerName = uid,
        form = if (hasForm) FormSummary("M", score, 7.0, 7.0, 3, 3, 200, score != null) else null,
    )

    @Test
    @DisplayName("양 팀을 한 번에 조회해 점수순으로 놓고, 표본 부족과 폼 없는 선수는 뒤에 남긴다")
    fun ordersSquadAndPicksFeatured() {
        given(fixtures.find("fx"))
            .willReturn(FixtureContext("fx", null, TeamRef(1, "h", "Home"), TeamRef(2, "a", "Away")))
        given(store.findSquads(listOf(1L, 2L))).willReturn(
            listOf(
                player(1, "none", hasForm = false),
                player(1, "short"),
                player(1, "good", 60.0),
                player(1, "best", 70.0),
                player(1, "zero", 0.0),
                player(2, "away-short"),
            ),
        )

        val forms = (reader.findForFixture("fx", 2) as DomainResult.Success).value

        assertThat(forms.home!!.players.map { it.playerUid }).containsExactly("best", "good", "zero", "short", "none")
        assertThat(forms.home!!.featured.map { it.playerUid }).containsExactly("best", "good")
        assertThat(forms.away!!.featured).isEmpty()
        verify(store, times(1)).findSquads(any())
    }

    @Test
    @DisplayName("없는 경기와 계산된 적 없는 선수는 NotFound")
    fun notFound() {
        assertThat(
            (reader.findForFixture("x", 3) as DomainResult.Fail).error,
        ).isInstanceOf(DomainFail.NotFound::class.java)
        assertThat(
            (reader.findForPlayer("t", "p") as DomainResult.Fail).error,
        ).isInstanceOf(DomainFail.NotFound::class.java)
    }
}
