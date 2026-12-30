package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.FormPreview
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.PlayerRecentForm
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.RecentStatsSummary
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
        featuredPerTeam: Int,
    ): DomainResult<FixtureForms, DomainFail> = reader.findForFixture(fixtureUid, featuredPerTeam)

    override fun findPlayerForm(
        teamUid: String,
        playerUid: String,
    ): DomainResult<PlayerRecentForm, DomainFail> = reader.findForPlayer(teamUid, playerUid)

    override fun refresh(): DomainResult<FormRefreshReport, DomainFail> = refresher.refresh()

    override fun preview(override: FormSettingsOverride): PlayerFormPreview = withNames(refresher.preview(override))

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
                        adjustedRating = form.adjustedRating,
                        games = form.games,
                        qualifyingGames = form.qualifyingGames,
                        minutes = form.minutes,
                        eligible = form.eligible,
                        summary = RecentStatsSummary.of(form.matches.map { it.minutes to it.stats }),
                    )
                },
        )
    }
}
