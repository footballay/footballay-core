package com.footballay.core.web.admin.playerform.service

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.common.result.map
import com.footballay.core.domain.playerform.FormPreview
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.infra.persistence.core.repository.PlayerCoreRepository
import com.footballay.core.infra.persistence.core.repository.TeamCoreRepository
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormResponse
import com.footballay.core.web.admin.playerform.dto.PreviewPlayerResponse
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AdminPlayerFormWebService(
    private val reader: PlayerFormReader,
    private val refresher: PlayerFormRefresher,
    private val playerCoreRepository: PlayerCoreRepository,
    private val teamCoreRepository: TeamCoreRepository,
) {
    @PreAuthorize("hasRole('ADMIN')")
    fun findFixtureForms(
        fixtureUid: String,
        limitPerTeam: Int,
        includeIneligible: Boolean,
    ): DomainResult<FixtureFormsResponse, DomainFail> =
        reader.findForFixture(fixtureUid, limitPerTeam, includeIneligible).map(FixtureFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun findPlayerForms(playerUid: String): List<PlayerFormResponse> =
        reader.findForPlayer(playerUid).map(PlayerFormResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun refresh(leagueUid: String): DomainResult<FormRefreshReport, DomainFail> = refresher.refresh(leagueUid)

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    fun preview(
        leagueUid: String,
        request: PlayerFormPreviewRequest,
    ): DomainResult<PlayerFormPreviewResponse, DomainFail> =
        refresher
            .preview(
                leagueUid,
                FormSettingsOverride(
                    window = request.window,
                    minMinutes = request.minMinutes,
                    minGames = request.minGames,
                    staleTeamDays = request.staleTeamDays,
                ),
            ).map(::toPreviewResponse)

    private fun toPreviewResponse(preview: FormPreview): PlayerFormPreviewResponse {
        val players = playerCoreRepository.findAllById(preview.forms.map { it.playerId }.toSet()).associateBy { it.id }
        val teams = teamCoreRepository.findAllById(preview.forms.map { it.teamId }.toSet()).associateBy { it.id }
        return PlayerFormPreviewResponse(
            report = preview.report,
            players =
                preview.forms.map { form ->
                    PreviewPlayerResponse(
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
