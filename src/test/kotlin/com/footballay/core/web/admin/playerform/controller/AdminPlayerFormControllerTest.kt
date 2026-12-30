package com.footballay.core.web.admin.playerform.controller

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.PriorSummary
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormDetailResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.RecentMatchResponse
import com.footballay.core.web.admin.playerform.service.AdminPlayerFormWebService
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.given
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Instant

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminPlayerFormControllerTest(
    @Autowired private val mockMvc: MockMvc,
) {
    @MockitoBean
    private lateinit var webService: AdminPlayerFormWebService

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("경기 양 팀 폼 조회는 featured 를 webservice 에 넘긴다")
    fun getFixtureForms_delegates() {
        given(webService.findFixtureForms(eq("fx1"), eq(5)))
            .willReturn(DomainResult.Success(FixtureFormsResponse("fx1", null, null, null)))

        mockMvc
            .get("/api/v1/admin/player-forms/fixtures/{fixtureUid}", "fx1") { param("featured", "5") }
            .andExpect {
                status { isOk() }
                jsonPath("$.fixtureUid") { value("fx1") }
            }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("없는 경기는 404")
    fun getFixtureForms_notFound() {
        given(webService.findFixtureForms(eq("missing"), eq(3)))
            .willReturn(DomainResult.Fail(DomainFail.NotFound("Fixture", "missing")))

        mockMvc.get("/api/v1/admin/player-forms/fixtures/{fixtureUid}", "missing").andExpect { status { isNotFound() } }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("한 선수의 최근 활약은 팀과 선수로 찾고, 원본 null 은 null 그대로 내보낸다")
    fun getPlayerForm_delegates() {
        val stats = MatchStats(shots = 3)
        given(webService.findPlayerForm("t1", "p1")).willReturn(
            DomainResult.Success(
                PlayerFormDetailResponse(
                    playerUid = "p1",
                    playerName = "Player",
                    teamUid = "t1",
                    teamName = "Team",
                    form = FormSummary("F", null, 7.0, 6.9, 1, 1, 90, false),
                    summary = RecentStatsSummary.of(listOf(90 to stats)),
                    matches = listOf(RecentMatchResponse(null, 90, 7.0, stats)),
                ),
            ),
        )

        mockMvc.get("/api/v1/admin/player-forms/teams/{teamUid}/players/{playerUid}", "t1", "p1").andExpect {
            status { isOk() }
            jsonPath("$.form.eligible") { value(false) }
            jsonPath("$.form.formScore") { value(null) }
            jsonPath("$.summary.shots.total") { value(3) }
            jsonPath("$.summary.goals.total") { value(0) }
            jsonPath("$.matches[0].stats.goals") { value(null) }
        }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("미리보기 기준값이 범위를 벗어나면 400")
    fun preview_rejectsInvalidOverride() {
        mockMvc
            .post("/api/v1/admin/player-forms/preview") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"window": 0}"""
            }.andExpect { status { isBadRequest() } }

        verify(webService, never()).preview(any())
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("미리보기 본문 없이도 설정값으로 계산한다")
    fun preview_withoutBody() {
        val report =
            FormRefreshReport(
                computedAt = Instant.EPOCH,
                kickoffFrom = Instant.EPOCH,
                loadedRows = 0,
                unlinkedRows = 0,
                duplicateRows = 0,
                teamMatches = 0,
                excludedTeamMatches = emptyMap(),
                players = 0,
                eligiblePlayers = 0,
                prior = PriorSummary(0.0, 1.0, 1.0, "ESTIMATED", 0),
                elapsedMs = 0,
            )
        given(webService.preview(eq(PlayerFormPreviewRequest())))
            .willReturn(PlayerFormPreviewResponse(report, emptyList()))

        mockMvc.post("/api/v1/admin/player-forms/preview").andExpect { status { isOk() } }

        verify(webService).preview(eq(PlayerFormPreviewRequest()))
    }

    @Test
    @DisplayName("로그인하지 않으면 어드민 API 를 부를 수 없다")
    fun anonymous_isRejected() {
        mockMvc.post("/api/v1/admin/player-forms/refresh").andExpect {
            status { isUnauthorized() }
        }

        verify(webService, never()).refresh()
    }

    @WithMockUser(roles = ["USER"])
    @Test
    @DisplayName("ADMIN 이 아니면 어드민 API 를 부를 수 없다")
    fun nonAdmin_isRejected() {
        mockMvc.get("/api/v1/admin/player-forms/teams/{teamUid}/players/{playerUid}", "t1", "p1").andExpect {
            status { isForbidden() }
        }

        verify(webService, never()).findPlayerForm(any(), any())
    }
}
