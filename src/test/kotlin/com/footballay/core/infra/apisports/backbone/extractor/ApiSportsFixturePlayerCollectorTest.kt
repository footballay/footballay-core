package com.footballay.core.infra.apisports.backbone.extractor

import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.module.kotlin.readValue
import com.footballay.core.config.JacksonConfig
import com.footballay.core.infra.apisports.match.ApiSportsFixtureSingle
import com.footballay.core.infra.apisports.shared.fetch.impl.ApiSportsV3MockFetcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ApiSportsFixturePlayerCollectorTest {
    private val objectMapper = JacksonConfig().objectMapper()

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L])
    @DisplayName("통계에만 등장하는 선수의 id가 0 이하이면 id 없는 선수로 보고 PlayerApiSports 생성 대상에서 제외합니다")
    fun statsOnlyPlayerWithNonPositiveIdIsExcluded(rawId: Long) {
        // given: 1557439 Callum Latif Olusesi 사례처럼 통계에 id 0으로만 등장하는 선수
        val baseline = ApiSportsV3MockFetcher(objectMapper).fetchFixtureSingle(1208397L)
        val tree = objectMapper.valueToTree<ObjectNode>(baseline)
        val teamStats = tree["response"][0]["players"][0]
        val homeTeamId = teamStats["team"]["id"].asLong()
        val statPlayer = teamStats["players"][0]["player"] as ObjectNode
        statPlayer.put("id", rawId)
        statPlayer.put("name", "Stats Only Player")
        val response = objectMapper.readValue<ApiSportsFixtureSingle>(tree.toString())

        // when
        val playersByTeam = ApiSportsFixturePlayerCollector().extractPlayersByTeam(response)

        // then
        val homePlayers = playersByTeam.getValue(homeTeamId)
        assertThat(homePlayers.map { it.name }).doesNotContain("Stats Only Player")
        assertThat(homePlayers.mapNotNull { it.apiId }).allMatch { it > 0 }
    }
}
