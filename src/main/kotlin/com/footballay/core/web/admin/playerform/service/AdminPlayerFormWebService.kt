package com.footballay.core.web.admin.playerform.service

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.common.result.map
import com.footballay.core.domain.facade.AdminPlayerFormFacade
import com.footballay.core.domain.facade.PlayerFormPreview
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormResponse
import com.footballay.core.web.admin.playerform.dto.PreviewPlayerResponse
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class AdminPlayerFormWebService(
    private val facade: AdminPlayerFormFacade,
) {
    @PreAuthorize("hasRole('ADMIN')")
    fun findFixtureForms(
        fixtureUid: String,
        limitPerTeam: Int,
        includeIneligible: Boolean,
    ): DomainResult<FixtureFormsResponse, DomainFail> =
        facade.findFixtureForms(fixtureUid, limitPerTeam, includeIneligible).map(FixtureFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun findPlayerForms(playerUid: String): List<PlayerFormResponse> =
        facade.findPlayerForms(playerUid).map(PlayerFormResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun refresh(leagueUid: String): DomainResult<FormRefreshReport, DomainFail> = facade.refresh(leagueUid)

    @PreAuthorize("hasRole('ADMIN')")
    fun preview(
        leagueUid: String,
        request: PlayerFormPreviewRequest,
    ): DomainResult<PlayerFormPreviewResponse, DomainFail> =
        facade
            .preview(
                leagueUid,
                FormSettingsOverride(
                    window = request.window,
                    minMinutes = request.minMinutes,
                    minGames = request.minGames,
                    staleTeamDays = request.staleTeamDays,
                ),
            ).map(::toResponse)

    private fun toResponse(preview: PlayerFormPreview) =
        PlayerFormPreviewResponse(
            report = preview.report,
            players =
                preview.players.map {
                    PreviewPlayerResponse(
                        playerUid = it.playerUid,
                        playerName = it.playerName,
                        teamUid = it.teamUid,
                        teamName = it.teamName,
                        position = it.position,
                        formScore = it.formScore,
                        avgRating = it.avgRating,
                        games = it.games,
                        minutes = it.minutes,
                        eligible = it.eligible,
                        stats = it.stats,
                    )
                },
        )
}
