package com.footballay.core.web.admin.playerform.controller

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.web.admin.playerform.dto.FixtureFormsResponse
import com.footballay.core.web.admin.playerform.dto.PlayerFormPreviewRequest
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
    @DisplayName("경기 양 팀 폼 조회는 limit 와 includeIneligible 를 webservice 에 넘긴다")
    fun getFixtureForms_delegates() {
        given(webService.findFixtureForms(eq("fx1"), eq(3), eq(true)))
            .willReturn(DomainResult.Success(FixtureFormsResponse("fx1", null, "lg1", "LEAGUE:lg1", null, null)))

        mockMvc
            .get("/api/v1/admin/player-forms/fixtures/{fixtureUid}", "fx1") {
                param("limit", "3")
                param("includeIneligible", "true")
            }.andExpect {
                status { isOk() }
                jsonPath("$.scopeKey") { value("LEAGUE:lg1") }
            }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("없는 경기는 404")
    fun getFixtureForms_notFound() {
        given(webService.findFixtureForms(eq("missing"), eq(5), eq(false)))
            .willReturn(DomainResult.Fail(DomainFail.NotFound("Fixture", "missing")))

        mockMvc.get("/api/v1/admin/player-forms/fixtures/{fixtureUid}", "missing").andExpect { status { isNotFound() } }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("한 선수 폼 조회")
    fun getPlayerForms_delegates() {
        given(webService.findPlayerForms("p1")).willReturn(emptyList())

        mockMvc.get("/api/v1/admin/player-forms/players/{playerUid}", "p1").andExpect {
            status { isOk() }
            jsonPath("$") { isArray() }
        }
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("미리보기 기준값이 범위를 벗어나면 400")
    fun preview_rejectsInvalidOverride() {
        mockMvc
            .post("/api/v1/admin/player-forms/leagues/{leagueUid}/preview", "lg1") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"window": 0}"""
            }.andExpect { status { isBadRequest() } }

        verify(webService, never()).preview(any(), any())
    }

    @WithMockUser(roles = ["ADMIN"])
    @Test
    @DisplayName("미리보기 본문 없이도 설정값으로 계산한다")
    fun preview_withoutBody() {
        given(webService.preview(eq("lg1"), eq(PlayerFormPreviewRequest())))
            .willReturn(DomainResult.Fail(DomainFail.NotFound("LeagueCurrentSeason", "lg1")))

        mockMvc
            .post("/api/v1/admin/player-forms/leagues/{leagueUid}/preview", "lg1")
            .andExpect { status { isNotFound() } }

        verify(webService).preview(eq("lg1"), eq(PlayerFormPreviewRequest()))
    }

    @Test
    @DisplayName("로그인하지 않으면 어드민 API 를 부를 수 없다")
    fun anonymous_isRejected() {
        mockMvc.post("/api/v1/admin/player-forms/leagues/{leagueUid}/refresh", "lg1").andExpect {
            status { is4xxClientError() }
        }

        verify(webService, never()).refresh(any())
    }

    @WithMockUser(roles = ["USER"])
    @Test
    @DisplayName("ADMIN 이 아니면 어드민 API 를 부를 수 없다")
    fun nonAdmin_isRejected() {
        // 권한 거부 예외는 GlobalExceptionAdvice 가 /api 경로에서 400 으로 바꿔 돌려준다(기존 동작)
        mockMvc.get("/api/v1/admin/player-forms/players/{playerUid}", "p1").andExpect {
            status { is4xxClientError() }
        }

        verify(webService, never()).findPlayerForms(any())
    }
}
