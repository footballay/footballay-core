package com.footballay.core.web.admin.playerform.service

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.common.result.map
import com.footballay.core.domain.facade.AdminPlayerFormFacade
import com.footballay.core.domain.facade.PlayerFormFacade
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormsResponse
import com.footballay.core.web.admin.playerform.dto.TeamFormsResponse
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class AdminPlayerFormWebService(
    private val playerFormFacade: PlayerFormFacade,
    private val adminFacade: AdminPlayerFormFacade,
) {
    @PreAuthorize("hasRole('ADMIN')")
    fun findFixtureForms(fixtureUid: String): DomainResult<FixtureFormsResponse, DomainFail> =
        playerFormFacade.findFixtureForms(fixtureUid).map(FixtureFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun findTeamForms(teamUid: String): DomainResult<TeamFormsResponse, DomainFail> =
        playerFormFacade.findTeamForms(teamUid).map(TeamFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun findPlayerForms(playerUid: String): DomainResult<PlayerFormsResponse, DomainFail> =
        playerFormFacade.findPlayerForms(playerUid).map(PlayerFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun refresh(): DomainResult<FormRefreshReport, DomainFail> = adminFacade.refresh()

    @PreAuthorize("hasRole('ADMIN')")
    fun preview(request: PlayerFormPreviewRequest): PlayerFormPreviewResponse =
        PlayerFormPreviewResponse.from(
            adminFacade.preview(
                FormSettingsOverride(
                    window = request.window,
                    lookbackDays = request.lookbackDays,
                    minMinutes = request.minMinutes,
                    minGames = request.minGames,
                ),
            ),
        )
}
