package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.common.result.map
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.FormPreview
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.HighlightedForm
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import org.springframework.stereotype.Service

@Service
class AdminPlayerFormFacadeImpl(
    private val reader: PlayerFormReader,
    private val refresher: PlayerFormRefresher,
    private val nameLookup: CoreNameLookupPort,
) : AdminPlayerFormFacade {
    override fun findFixtureForms(
        fixtureUid: String,
        limitPerTeam: Int,
        includeIneligible: Boolean,
    ): DomainResult<FixtureForms, DomainFail> = reader.findForFixture(fixtureUid, limitPerTeam, includeIneligible)

    override fun findPlayerForms(playerUid: String): List<HighlightedForm> = reader.findForPlayer(playerUid)

    override fun refresh(leagueUid: String): DomainResult<FormRefreshReport, DomainFail> = refresher.refresh(leagueUid)

    override fun preview(
        leagueUid: String,
        override: FormSettingsOverride,
    ): DomainResult<PlayerFormPreview, DomainFail> = refresher.preview(leagueUid, override).map(::withNames)

    private fun withNames(preview: FormPreview): PlayerFormPreview {
        val players = nameLookup.findPlayers(preview.forms.map { it.playerId })
        val teams = nameLookup.findTeams(preview.forms.map { it.teamId })
        return PlayerFormPreview(
            report = preview.report,
            players =
                preview.forms.map { form ->
                    PreviewPlayer(
                        playerUid = players[form.playerId]?.uid,
                        playerName = players[form.playerId]?.name,
                        teamUid = teams[form.teamId]?.uid,
                        teamName = teams[form.teamId]?.name,
                        position = form.position,
                        formScore = form.formScore,
                        avgRating = form.avgRating,
                        games = form.games,
                        minutes = form.minutes,
                        eligible = form.eligible,
                        stats = form.stats,
                    )
                },
        )
    }
}
