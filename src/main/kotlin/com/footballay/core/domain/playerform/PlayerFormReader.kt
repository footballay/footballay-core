package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.highlight.Highlight
import com.footballay.core.domain.playerform.highlight.HighlightPicker
import com.footballay.core.domain.playerform.model.FormScope
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.PlayerFormView
import com.footballay.core.domain.playerform.port.TeamRef
import org.springframework.stereotype.Service

data class HighlightedForm(
    val form: PlayerFormView,
    val highlights: List<Highlight>,
)

data class TeamForms(
    val team: TeamRef,
    val players: List<HighlightedForm>,
)

data class FixtureForms(
    val fixture: FixtureContext,
    val scopeKey: String,
    val home: TeamForms?,
    val away: TeamForms?,
)

/**
 * 폼 조회 진입점입니다. 계산은 하지 않고 `player_form` 만 읽습니다.
 */
@Service
class PlayerFormReader(
    private val fixtureContextPort: FixtureContextPort,
    private val store: PlayerFormStore,
    private val settings: PlayerFormSettings,
) {
    /**
     * 경기 양 팀의 폼 상위 선수. 경기가 속한 리그 범위에서 읽습니다.
     *
     * @param includeIneligible true 면 노출 기준(20분 이상 2경기)을 못 넘은 선수도 포함합니다
     */
    fun findForFixture(
        fixtureUid: String,
        limitPerTeam: Int,
        includeIneligible: Boolean,
    ): DomainResult<FixtureForms, DomainFail> {
        val fixture =
            fixtureContextPort.find(fixtureUid) ?: return DomainResult.Fail(DomainFail.NotFound("Fixture", fixtureUid))
        val scopeKey = FormScope(fixture.leagueUid).key
        val teams = listOfNotNull(fixture.home, fixture.away)
        val byTeam =
            store
                .findByTeams(scopeKey, teams.map { it.id })
                .filter { includeIneligible || it.eligible }
                .groupBy { it.teamId }

        fun teamForms(team: TeamRef?) =
            team?.let {
                TeamForms(
                    team = it,
                    players =
                        byTeam[it.id]
                            .orEmpty()
                            .sortedByDescending { form -> form.formScore }
                            .take(limitPerTeam)
                            .map(::highlighted),
                )
            }

        return DomainResult.Success(FixtureForms(fixture, scopeKey, teamForms(fixture.home), teamForms(fixture.away)))
    }

    /** 한 선수의 폼. 범위(리그)별로 한 줄씩입니다. 계산된 적이 없으면 빈 목록입니다. */
    fun findForPlayer(playerUid: String): List<HighlightedForm> =
        store.findByPlayerUids(listOf(playerUid)).sortedByDescending { it.computedAt }.map(::highlighted)

    private fun highlighted(form: PlayerFormView) =
        HighlightedForm(form, HighlightPicker.pick(form.stats, settings.highlightPercentile))
}
