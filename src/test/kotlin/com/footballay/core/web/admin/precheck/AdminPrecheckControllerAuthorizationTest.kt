package com.footballay.core.web.admin.precheck

import com.footballay.core.infra.precheck.candidate.CandidateService
import com.footballay.core.infra.precheck.evaluate.PrecheckReportService
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.quality.PrecheckQualityService
import com.footballay.core.infra.precheck.quality.PrecheckStatusService
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.mockito.Mockito.mockingDetails
import org.mockito.kotlin.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * `/api` 아래 경로는 URL 규칙에서 permitAll이라, precheck admin API의 인가는 controller의 `@PreAuthorize`에만 기댑니다.
 * 응답 코드(로그인 안 함 401, 권한 없음 403)와 함께 "뒤쪽 bean이 한 번도 불리지 않았는가"를 봅니다. 응답 코드만으로는 거부가 일어난 지점을 알 수 없기 때문입니다.
 * 요청은 모두 형식이 맞게 보냅니다. 파라미터나 본문이 틀리면 인가 전에 400이 나서, `@PreAuthorize`가 빠져도 이 테스트가 통과해 버리기 때문입니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminPrecheckControllerAuthorizationTest(
    @Autowired private val mockMvc: MockMvc,
) {
    @MockitoBean lateinit var candidateService: CandidateService

    @MockitoBean lateinit var registrationService: TargetRegistrationService

    @MockitoBean lateinit var targetRepository: FixturePrecheckTargetRepository

    @MockitoBean lateinit var pollRepository: FixturePrecheckPollRepository

    @MockitoBean lateinit var jobRegistrar: PrecheckJobRegistrar

    @MockitoBean lateinit var reportService: PrecheckReportService

    @MockitoBean lateinit var rawStore: PrecheckRawStore

    @MockitoBean lateinit var qualityService: PrecheckQualityService

    @MockitoBean lateinit var statusService: PrecheckStatusService

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("endpoints")
    @DisplayName("로그인하지 않은 요청은 어떤 precheck endpoint에도 닿지 못한다")
    fun anonymousIsDenied(
        method: HttpMethod,
        path: String,
    ) {
        assertDenied(method, path, HttpStatus.UNAUTHORIZED)
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("endpoints")
    @WithMockUser(roles = ["USER"])
    @DisplayName("ADMIN이 아닌 사용자는 어떤 precheck endpoint에도 닿지 못한다")
    fun nonAdminIsDenied(
        method: HttpMethod,
        path: String,
    ) {
        assertDenied(method, path, HttpStatus.FORBIDDEN)
    }

    @Test
    @WithMockUser(roles = ["ADMIN"])
    @DisplayName("ADMIN은 precheck endpoint에 닿는다")
    fun adminIsAllowed() {
        mockMvc.perform(request(HttpMethod.GET, "/api/v1/admin/precheck/status")).andExpect(status().isOk)
        mockMvc.perform(request(HttpMethod.GET, "/api/v1/admin/precheck/quality")).andExpect(status().isOk)

        verify(statusService).status()
        verify(qualityService).quality(null, null)
    }

    private fun assertDenied(
        method: HttpMethod,
        path: String,
        expected: HttpStatus,
    ) {
        val response =
            mockMvc
                .perform(
                    request(method, path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"sportmonksFixturePrecheckId":1,"apisportsFixturePrecheckId":2}"""),
                ).andReturn()
                .response

        assertThat(response.status).isEqualTo(expected.value())
        val mocks =
            listOf(
                candidateService,
                registrationService,
                targetRepository,
                pollRepository,
                jobRegistrar,
                reportService,
                rawStore,
                qualityService,
                statusService,
            )
        mocks.forEach { assertThat(mockingDetails(it).invocations).isEmpty() }
    }

    companion object {
        @JvmStatic
        fun endpoints() =
            listOf(
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/status"),
                Arguments.of(
                    HttpMethod.GET,
                    "/api/v1/admin/precheck/quality?from=2026-12-01T00:00:00Z&to=2026-12-31T00:00:00Z",
                ),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/leagues"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/candidates?leaguePrecheckId=1"),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/precheck/candidates/refresh?leaguePrecheckId=1"),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/precheck/targets"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/targets"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/targets/1"),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/precheck/targets/1/cancel"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/targets/1/polls"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/targets/1/report"),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/precheck/targets/1/report/recompute"),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/precheck/polls/1/raw"),
            )
    }
}
