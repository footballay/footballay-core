package com.footballay.core.web.admin.playerform.controller

import com.footballay.core.common.result.toResponseEntity
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormResponse
import com.footballay.core.web.admin.playerform.service.AdminPlayerFormWebService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 선수 폼 어드민 API. 사용자용 읽기 API 는 릴리즈 때 `/api/v1/football/...` 아래에 따로 둡니다.
 *
 * `SecurityConfig` 의 URL 규칙은 `/admin` 아래만 막고 `/api/v1/admin` 아래는 막지 않으므로, 권한 검사는 [PreAuthorize] 가 전부입니다.
 */
@Tag(name = "Admin - PlayerForm", description = "선수 폼 점수 조회, 다시 계산, 미리보기")
@SecurityRequirement(name = "cookieAuth")
@Validated
@RestController
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/api/v1/admin/player-forms")
class AdminPlayerFormController(
    private val webService: AdminPlayerFormWebService,
) {
    @Operation(summary = "경기 양 팀의 폼 상위 선수", description = "경기가 속한 리그 범위의 저장된 폼을 팀별 점수 순으로 돌려줍니다.")
    @GetMapping("/fixtures/{fixtureUid}")
    fun getFixtureForms(
        @PathVariable fixtureUid: String,
        @RequestParam(defaultValue = "5") @Min(1) @Max(30) limit: Int,
        @RequestParam(defaultValue = "false") includeIneligible: Boolean,
    ): ResponseEntity<FixtureFormsResponse> =
        webService.findFixtureForms(fixtureUid, limit, includeIneligible).toResponseEntity()

    @Operation(summary = "한 선수의 폼", description = "선수가 가진 모든 범위(리그)의 폼. 계산된 적이 없으면 빈 목록입니다.")
    @GetMapping("/players/{playerUid}")
    fun getPlayerForms(
        @PathVariable playerUid: String,
    ): List<PlayerFormResponse> = webService.findPlayerForms(playerUid)

    @Operation(summary = "리그 폼 다시 계산", description = "리그 현재 시즌의 폼을 계산해 저장된 결과를 통째로 교체합니다. 스케줄 작업과 같은 경로입니다.")
    @PostMapping("/leagues/{leagueUid}/refresh")
    fun refresh(
        @PathVariable leagueUid: String,
    ): ResponseEntity<FormRefreshReport> = webService.refresh(leagueUid).toResponseEntity()

    @Operation(summary = "리그 폼 미리보기", description = "기준값을 바꿔 계산만 하고 저장하지 않습니다.")
    @PostMapping("/leagues/{leagueUid}/preview")
    fun preview(
        @PathVariable leagueUid: String,
        @Valid @RequestBody(required = false) request: PlayerFormPreviewRequest?,
    ): ResponseEntity<PlayerFormPreviewResponse> =
        webService.preview(leagueUid, request ?: PlayerFormPreviewRequest()).toResponseEntity()
}
