package com.footballay.core.web.admin.playerform.service

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.common.result.map
import com.footballay.core.domain.facade.AdminPlayerFormFacade
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormDetailResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class AdminPlayerFormWebService(
    private val facade: AdminPlayerFormFacade,
) {
    @PreAuthorize("hasRole('ADMIN')")
    fun findFixtureForms(
        fixtureUid: String,
        featuredPerTeam: Int,
    ): DomainResult<FixtureFormsResponse, DomainFail> =
        facade.findFixtureForms(fixtureUid, featuredPerTeam).map(FixtureFormsResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun findPlayerForm(
        teamUid: String,
        playerUid: String,
    ): DomainResult<PlayerFormDetailResponse, DomainFail> =
        facade.findPlayerForm(teamUid, playerUid).map(PlayerFormDetailResponse::from)

    @PreAuthorize("hasRole('ADMIN')")
    fun refresh(): DomainResult<FormRefreshReport, DomainFail> = facade.refresh()

    @PreAuthorize("hasRole('ADMIN')")
    fun preview(request: PlayerFormPreviewRequest): PlayerFormPreviewResponse =
        PlayerFormPreviewResponse.from(
            facade.preview(
                FormSettingsOverride(
                    window = request.window,
                    lookbackDays = request.lookbackDays,
                    minMinutes = request.minMinutes,
                    minGames = request.minGames,
                ),
            ),
        )
}
