package com.footballay.core.infra.apisports.shared.fetch.impl

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.core.JacksonException
import tools.jackson.core.exc.StreamReadException
import tools.jackson.databind.ObjectMapper

/** Jackson 3의 [JacksonException]은 IOException이 아니므로, 파싱 실패도 파일 경로를 담은 예외로 감싸는지 확인한다. */
class ApiSportsV3MockFetcherParsingFailureTest {
    private val objectMapper =
        mockk<ObjectMapper> {
            every { readTree(any<String>()) } throws StreamReadException(null, "malformed json")
        }
    private val fetcher = ApiSportsV3MockFetcher(objectMapper)

    @Test
    fun `fixture json parsing failure is wrapped with the resource path`() {
        assertThatThrownBy { fetcher.fetchFixtureSingle(1208021L) }
            .isExactlyInstanceOf(RuntimeException::class.java)
            .hasMessageContaining("fixture_1208021.json")
            .hasCauseInstanceOf(JacksonException::class.java)
    }

    @Test
    fun `teams json parsing failure is wrapped with the resource path`() {
        assertThatThrownBy { fetcher.fetchTeamsOfLeague(39L, 2024) }
            .isExactlyInstanceOf(RuntimeException::class.java)
            .hasMessageContaining("teamsOfLeague_leagueId39_season2024.json")
            .hasCauseInstanceOf(JacksonException::class.java)
    }
}
