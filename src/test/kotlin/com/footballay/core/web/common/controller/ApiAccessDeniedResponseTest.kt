package com.footballay.core.web.common.controller

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/**
 * 실제 보안 설정에서 `@PreAuthorize` 거부가 어떤 응답이 되는지 확인합니다.
 * `/api` 아래 경로는 URL 규칙에서 permitAll이라, 거부는 메서드 보안에서 나와 MVC 예외 처리로 갑니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiAccessDeniedResponseTest(
    @Autowired private val mockMvc: MockMvc,
) {
    @Test
    @DisplayName("로그인하지 않으면 v1·레거시 admin API 모두 401 JSON으로 응답한다")
    fun anonymousGets401() {
        listOf("/api/v1/admin/quartz/jobs", "/api/admin/me").forEach { path ->
            mockMvc.get(path).andExpect {
                status { isUnauthorized() }
                content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
                content { json("""{"code":"UNAUTHENTICATED","message":"로그인이 필요합니다."}""", JsonCompareMode.STRICT) }
            }
        }
    }

    @Test
    @WithMockUser(roles = ["USER"])
    @DisplayName("권한이 없는 사용자는 v1·레거시 admin API 모두 403 JSON으로 응답한다")
    fun nonAdminGets403() {
        listOf("/api/v1/admin/quartz/jobs", "/api/admin/me").forEach { path ->
            mockMvc.get(path).andExpect {
                status { isForbidden() }
                content { json("""{"code":"FORBIDDEN","message":"권한이 없습니다."}""", JsonCompareMode.STRICT) }
            }
        }
    }

    @Test
    @DisplayName("URL 규칙으로 막는 admin 페이지는 기존처럼 로그인으로 보낸다")
    fun adminPageKeepsLoginRedirect() {
        mockMvc.get("/admin").andExpect { status { is3xxRedirection() } }
    }
}
