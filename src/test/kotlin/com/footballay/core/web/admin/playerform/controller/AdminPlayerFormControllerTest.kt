package com.footballay.core.web.admin.playerform.controller

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.LeagueFormDetailResponse
import com.footballay.core.web.admin.playerform.dto.OverallRecordResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerTeamFormsResponse
import com.footballay.core.web.admin.playerform.dto.RecentMatchResponse
import com.footballay.core.web.admin.playerform.dto.TeamFormsResponse
import com.footballay.core.web.admin.playerform.service.AdminPlayerFormWebService
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.given
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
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
    @DisplayName("경기 양 팀 폼 조회")
    fun getFixtureForms_delegates() {
        given(webService.findFixtureForms("fx1"))
            .willReturn(DomainResult.Success(FixtureFormsResponse("fx1", null, null, null)))

        mockMvc
            .get("/api/v1/admin/fixtures/{fixtureUid}/player-forms", "fx1")
            .andExpect {
                status { isOk() }
                jsonPath("$.fixtureUid") { value("fx1") }
            }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("없는 경기는 404")
    fun getFixtureForms_notFound() {
        given(webService.findFixtureForms("missing"))
            .willReturn(DomainResult.Fail(DomainFail.NotFound("Fixture", "missing")))

        mockMvc.get("/api/v1/admin/fixtures/{fixtureUid}/player-forms", "missing").andExpect { status { isNotFound() } }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("한 팀 선수단 폼 조회")
    fun getTeamForms_delegates() {
        given(webService.findTeamForms("t1"))
            .willReturn(DomainResult.Success(TeamFormsResponse("t1", "Team", emptyList())))

        mockMvc.get("/api/v1/admin/teams/{teamUid}/player-forms", "t1").andExpect {
            status { isOk() }
            jsonPath("$.teamUid") { value("t1") }
        }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("선수 폼은 팀별, 대회별로 나뉘고, 원본 null 은 null 그대로 내보낸다")
    fun getPlayerForms_delegates() {
        val stats = MatchStats(shots = 3)
        val recentStats = RecentStatsSummary.of(listOf(90 to stats))
        val leagueForm =
            LeagueFormDetailResponse(
                leagueUid = "l1",
                leagueName = "EPL",
                form = FormSummary("F", null, 7.0, 6.9, 1, 1, 90, false),
                recentStats = recentStats,
                matches = listOf(RecentMatchResponse(null, 90, 7.0, stats)),
            )
        val overall = OverallRecordResponse(1, 90, 7.0, recentStats, emptyList())
        given(webService.findPlayerForms("p1")).willReturn(
            DomainResult.Success(
                PlayerFormsResponse(
                    "p1",
                    "Player",
                    listOf(PlayerTeamFormsResponse("t1", "Team", overall, listOf(leagueForm))),
                ),
            ),
        )

        mockMvc.get("/api/v1/admin/players/{playerUid}/forms", "p1").andExpect {
            status { isOk() }
            jsonPath("$.playerUid") { value("p1") }
            jsonPath("$.teams[0].teamUid") { value("t1") }
            jsonPath("$.teams[0].overall.avgRating") { value(7.0) }
            jsonPath("$.teams[0].forms[0].leagueUid") { value("l1") }
            jsonPath("$.teams[0].forms[0].form.eligible") { value(false) }
            jsonPath("$.teams[0].forms[0].form.formScore") { value(null) }
            jsonPath("$.teams[0].forms[0].recentStats.shots.total") { value(3) }
            jsonPath("$.teams[0].forms[0].recentStats.goals.total") { value(0) }
            jsonPath("$.teams[0].forms[0].matches[0].stats.goals") { value(null) }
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
                forms = 0,
                eligibleForms = 0,
                priors = emptyList(),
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
        listOf("fixtures/x/player-forms", "teams/x/player-forms", "players/x/forms").forEach {
            mockMvc.get("/api/v1/admin/$it").andExpect { status { isForbidden() } }
        }

        verifyNoInteractions(webService)
    }
}
