package com.footballay.core.web.admin.playerform.controller

import com.footballay.core.common.result.toResponseEntity
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormsResponse
import com.footballay.core.web.admin.playerform.dto.TeamFormsResponse
import com.footballay.core.web.admin.playerform.service.AdminPlayerFormWebService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 선수 폼 어드민 API. 사용자용 읽기 API 는 릴리즈 때 `/api/v1/football/...` 아래에 따로 둡니다.
 *
 * `SecurityConfig` 의 URL 규칙은 `/admin` 아래만 막고 `/api/v1/admin` 아래는 막지 않으므로, 권한 검사는 [PreAuthorize] 가 전부입니다.
 */
@Tag(name = "Admin - PlayerForm", description = "선수 폼 점수 조회, 다시 계산, 미리보기")
@SecurityRequirement(name = "cookieAuth")
@RestController
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/api/v1/admin")
class AdminPlayerFormController(
    private val webService: AdminPlayerFormWebService,
) {
    @Operation(
        summary = "경기 양 팀 선수단의 폼",
        description =
            "양 팀 현재 선수단 전원을 이름순으로 돌려줍니다. " +
                "선수마다 대회별 폼(forms)과 대회를 가리지 않은 최근 기록(overall)이 있고, 뛴 기록이 없는 선수도 들어 있습니다.",
    )
    @GetMapping("/fixtures/{fixtureUid}/player-forms")
    fun getFixtureForms(
        @PathVariable fixtureUid: String,
    ): ResponseEntity<FixtureFormsResponse> = webService.findFixtureForms(fixtureUid).toResponseEntity()

    @Operation(
        summary = "한 팀 선수단의 폼",
        description = "경기와 상관없이 한 팀을 봅니다. 경기 양 팀 조회의 한쪽 팀과 같은 모양입니다.",
    )
    @GetMapping("/teams/{teamUid}/player-forms")
    fun getTeamForms(
        @PathVariable teamUid: String,
    ): ResponseEntity<TeamFormsResponse> = webService.findTeamForms(teamUid).toResponseEntity()

    @Operation(
        summary = "한 선수의 팀별, 대회별 폼",
        description =
            "클럽, 국가대표, 이전 팀을 섞지 않고 팀마다 대회별 폼(forms)과 대회를 가리지 않은 최근 기록(overall)을 돌려줍니다. " +
                "대회별 폼에는 계산에 쓴 경기 목록이 들어 있습니다.",
    )
    @GetMapping("/players/{playerUid}/forms")
    fun getPlayerForms(
        @PathVariable playerUid: String,
    ): ResponseEntity<PlayerFormsResponse> = webService.findPlayerForms(playerUid).toResponseEntity()

    @Operation(summary = "폼 다시 계산", description = "전체 폼을 다시 계산해 바뀐 행만 저장합니다. 스케줄 작업과 같은 경로입니다.")
    @PostMapping("/player-forms/refresh")
    fun refresh(): ResponseEntity<FormRefreshReport> = webService.refresh().toResponseEntity()

    @Operation(summary = "폼 미리보기", description = "기준값을 바꿔 계산만 하고 저장하지 않습니다.")
    @PostMapping("/player-forms/preview")
    fun preview(
        @Valid @RequestBody(required = false) request: PlayerFormPreviewRequest?,
    ): PlayerFormPreviewResponse = webService.preview(request ?: PlayerFormPreviewRequest())
}
