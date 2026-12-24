package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FormPreview
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class AdminPlayerFormFacadeImplTest {
    private val reader: PlayerFormReader = mock()
    private val refresher: PlayerFormRefresher = mock()
    private val nameLookup: CoreNameLookupPort = mock()
    private val facade = AdminPlayerFormFacadeImpl(reader, refresher, nameLookup)

    @Test
    fun `미리보기 결과에 선수와 팀의 uid와 이름을 붙이고 core에 없으면 null로 둔다`() {
        val report: FormRefreshReport = mock()
        val known = form(playerId = 1, teamId = 10)
        val gone = form(playerId = 2, teamId = 20)
        val override = FormSettingsOverride(minMinutes = 30)
        whenever(
            refresher.preview("lg", override),
        ).thenReturn(DomainResult.Success(FormPreview(report, listOf(known, gone))))
        whenever(nameLookup.findPlayers(any())).thenReturn(mapOf(1L to CoreRef(1, "p-1", "Saka")))
        whenever(nameLookup.findTeams(any())).thenReturn(mapOf(10L to CoreRef(10, "t-10", "Arsenal")))

        val result = facade.preview("lg", override)

        val preview = (result as DomainResult.Success).value
        assertThat(preview.report).isSameAs(report)
        assertThat(preview.players[0])
            .extracting("playerUid", "playerName", "teamUid", "teamName", "formScore")
            .containsExactly("p-1", "Saka", "t-10", "Arsenal", 61.5)
        assertThat(preview.players[1])
            .extracting("playerUid", "playerName", "teamUid", "teamName")
            .containsExactly(null, null, null, null)
    }

    private fun form(
        playerId: Long,
        teamId: Long,
    ) = PlayerForm(
        playerId = playerId,
        teamId = teamId,
        position = "F",
        formScore = 61.5,
        avgRating = 7.2,
        games = 5,
        minutes = 420,
        eligible = true,
        stats = emptyMap(),
    )
}
