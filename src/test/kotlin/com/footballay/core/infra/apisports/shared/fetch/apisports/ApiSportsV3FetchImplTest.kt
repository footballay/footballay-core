package com.footballay.core.infra.apisports.shared.fetch.apisports

import com.footballay.core.infra.apisports.APISPORTS_FIXTURE_ID_MAU_FUL
import com.footballay.core.infra.apisports.shared.fetch.impl.ApiSportsV3FetchImpl
import com.footballay.core.logger
import com.footballay.core.prettyPrintJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Disabled
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import kotlin.test.Test

@SpringBootTest
@ActiveProfiles("dev", "devrealapi")
@Disabled("실제 API를 호출하므로 기본 테스트에서는 제외합니다")
class ApiSportsV3FetchImplTest {
    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var apiSportsV3FetchImpl: ApiSportsV3FetchImpl

    private val log = logger()

    @Test
    fun `상태 조회 테스트`() {
        log.info("Testing getStatus")
        val requestStatus = apiSportsV3FetchImpl.fetchStatus()
        log.info("Response: ${prettyPrintJson(objectMapper, requestStatus)}")
        assertThat(requestStatus)
            .withFailMessage("Response status is null")
            .isNotNull()
    }

    @Test
    fun `현재 리그 조회 테스트`() {
        log.info("Testing getLeagues")
        val requestLeaguesCurrent = apiSportsV3FetchImpl.fetchLeaguesCurrent()
        log.info("Response: ${prettyPrintJson(objectMapper, requestLeaguesCurrent)}")
        assertThat(requestLeaguesCurrent.response)
            .withFailMessage("Response leagues current is empty")
            .isNotEmpty()
    }

    @Test
    fun `리그 팀 조회 테스트`() {
        log.info("Testing getTeamsOfLeague")
        val requestTeamsOfLeague = apiSportsV3FetchImpl.fetchTeamsOfLeague(leagueApiId = 39, season = 2023)
        log.info("Response: ${prettyPrintJson(objectMapper, requestTeamsOfLeague)}")
        assertThat(requestTeamsOfLeague.response)
            .withFailMessage("Response teams of league is empty")
            .isNotEmpty()
    }

    @Test
    fun `팀 스쿼드 조회 테스트`() {
        log.info("Testing getSquadOfTeam")
        val requestSquadOfTeam = apiSportsV3FetchImpl.fetchSquadOfTeam(teamApiId = 40)
        log.info("Response: ${prettyPrintJson(objectMapper, requestSquadOfTeam)}")
        assertThat(requestSquadOfTeam.response)
            .withFailMessage("Response squad of team is empty")
            .isNotEmpty()
    }

    @Test
    fun `리그 경기 조회 테스트`() {
        log.info("Testing getFixturesOfLeague")
        val requestFixturesOfLeague = apiSportsV3FetchImpl.fetchFixturesOfLeague(leagueApiId = 39, season = 2023)
        log.info("Response: ${prettyPrintJson(objectMapper, requestFixturesOfLeague)}")
        assertThat(requestFixturesOfLeague.response)
            .withFailMessage("Response fixtures of league is empty")
            .isNotEmpty()
    }

    @Test
    fun `단일 경기 조회 테스트`() {
        log.info("Testing getFixtureSingle")
        val requestFixtureSingle = apiSportsV3FetchImpl.fetchFixtureSingle(APISPORTS_FIXTURE_ID_MAU_FUL)
        log.info("Response: ${prettyPrintJson(objectMapper, requestFixtureSingle)}")
        assertThat(requestFixtureSingle.response)
            .withFailMessage("Response fixture single is empty")
            .isNotEmpty()
    }
}
