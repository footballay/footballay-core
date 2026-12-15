package com.footballay.core.infra.precheck.source.apisports

import com.fasterxml.jackson.databind.node.ObjectNode
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.MetricValue
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.observation.ScorePair
import com.footballay.core.infra.precheck.observation.Side
import com.footballay.core.infra.precheck.source.PrecheckTestJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant

/** 실측 응답(2026-12-13 Werder Bremen vs Leverkusen 종료, ApiSports fixture 1575255)으로 검증합니다. */
class AsObservationMapperTest {
    private val observedAt = Instant.parse("2026-12-14T10:41:00Z")

    private val rawJson = PrecheckTestJson.read("as_fixture_1575255_ft.json")

    private fun parse(json: String): AsFixture =
        PrecheckTestJson.objectMapper
            .readValue(json, AsFixtureResponse::class.java)
            .response!!
            .single()

    private val fixture: AsFixture = parse(rawJson)

    @Test
    @DisplayName("응답의 null periods는 0이 아니라 null로 남는다")
    fun mapsHeaderAndNullPeriods() {
        val obs = AsObservationMapper.map(fixture, 1575255L, observedAt)

        assertThat(obs.provider).isEqualTo(PrecheckProvider.API_SPORTS)
        assertThat(obs.providerFixtureId).isEqualTo(1575255L)
        assertThat(obs.status).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(obs.rawStatus).isEqualTo("FT")
        assertThat(obs.minute).isEqualTo(90)
        assertThat(obs.scheduledKickoffAt).isEqualTo(Instant.ofEpochSecond(1797186600))
        assertThat(obs.actualKickoffAt).isNull()
        assertThat(obs.secondHalfStartAt).isNull()
        assertThat(obs.score).isEqualTo(ScorePair(home = 0, away = 3))
        assertThat(obs.teams?.home?.id).isEqualTo(162L)
        assertThat(obs.lineupConfirmed).isNull()
        assertThat(obs.includeSet).isNull()
    }

    @Test
    @DisplayName("팀 통계: 퍼센트 문자열을 숫자로 읽고 derived가 아니다")
    fun mapsTeamStats() {
        val stats = requireNotNull(AsObservationMapper.map(fixture, 1575255L, observedAt).teamStats)

        assertThat(stats.getValue(Side.HOME)[CanonicalMetric.POSSESSION_PCT]).isEqualTo(MetricValue(40.0))
        assertThat(stats.getValue(Side.HOME)[CanonicalMetric.RED_CARDS]).isEqualTo(MetricValue(1.0))
        assertThat(stats.getValue(Side.AWAY)[CanonicalMetric.PASSES_TOTAL]).isEqualTo(MetricValue(632.0))
        assertThat(stats.getValue(Side.AWAY)[CanonicalMetric.PASSES_ACCURATE]).isEqualTo(MetricValue(579.0))
        assertThat(stats.getValue(Side.AWAY)[CanonicalMetric.PASS_ACCURACY_PCT]).isEqualTo(MetricValue(92.0))
    }

    @Test
    @DisplayName("이벤트: 종류 정규화, 이벤트 id 없음, 교체 player/assist는 해석 없이 그대로")
    fun mapsEvents() {
        val events = requireNotNull(AsObservationMapper.map(fixture, 1575255L, observedAt).events)

        assertThat(events).hasSize(17)
        assertThat(events).allSatisfy { assertThat(it.providerEventId).isNull() }
        assertThat(events.count { it.kind == EventKind.GOAL }).isEqualTo(3)
        assertThat(events.count { it.kind == EventKind.RED_CARD }).isEqualTo(1)

        val firstSub = events.first { it.kind == EventKind.SUBSTITUTION }
        assertThat(firstSub.side).isEqualTo(Side.HOME)
        assertThat(firstSub.rawType).isEqualTo("subst/Substitution 1")
        assertThat(firstSub.playerName).isEqualTo("Y. Regeer")
        assertThat(firstSub.relatedPlayerName).isEqualTo("S. Lynen")
    }

    @Test
    @DisplayName("라인업과 선수 통계: passes.accuracy는 정확한 패스 수로 읽는다")
    fun mapsLineupsAndPlayerStats() {
        val obs = AsObservationMapper.map(fixture, 1575255L, observedAt)

        val lineups = requireNotNull(obs.lineups)
        assertThat(lineups).hasSize(2)
        assertThat(lineups).allSatisfy { assertThat(it.starters).hasSize(11) }
        assertThat(lineups.first { it.side == Side.HOME }.formation).isEqualTo("4-2-3-1")

        val playerStats = requireNotNull(obs.playerStats)
        assertThat(playerStats).hasSize(40)
        val kofane = playerStats.first { it.playerId == 505295L }
        assertThat(kofane.side).isEqualTo(Side.AWAY)
        assertThat(kofane.minutes).isEqualTo(90)
        assertThat(kofane.rating).isEqualTo(7.3)
        assertThat(kofane.passesTotal).isEqualTo(14)
        assertThat(kofane.passesAccurate).isEqualTo(13)
        assertThat(kofane.goals).isEqualTo(1)
    }

    @Test
    @DisplayName("경기 분은 elapsed에 추가시간 extra를 더한 값이다")
    fun addsExtraTimeToMinute() {
        val root = PrecheckTestJson.objectMapper.readTree(rawJson)
        val status = root.path("response").get(0).path("fixture").path("status") as ObjectNode
        status.put("short", "1H").put("elapsed", 45).put("extra", 3)

        val obs = AsObservationMapper.map(parse(root.toString()), 1575255L, observedAt)

        assertThat(obs.minute).isEqualTo(48)
    }

    @Test
    @DisplayName("status.short 정규화")
    fun normalizesStatus() {
        assertThat(AsObservationMapper.normalizeStatus("NS")).isEqualTo(NormalizedStatus.NOT_STARTED)
        assertThat(AsObservationMapper.normalizeStatus("2H")).isEqualTo(NormalizedStatus.LIVE_2H)
        assertThat(AsObservationMapper.normalizeStatus("PEN")).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(AsObservationMapper.normalizeStatus("INT")).isEqualTo(NormalizedStatus.SUSPENDED)
        assertThat(AsObservationMapper.normalizeStatus("LIVE")).isEqualTo(NormalizedStatus.UNKNOWN)
    }

    @Test
    @DisplayName("공용 DTO라면 역직렬화가 실패할 null(팀 이름, 이벤트 type)도 해당 필드만 null로 읽는다")
    fun toleratesNullsInRequiredLookingFields() {
        val root = PrecheckTestJson.objectMapper.readTree(rawJson)
        val first = root.path("response").get(0)
        (first.path("teams").path("home") as ObjectNode).putNull("name")
        (first.path("events").get(0) as ObjectNode).putNull("type")
        (first.path("events").get(0).path("time") as ObjectNode).putNull("elapsed")

        val obs = AsObservationMapper.map(parse(root.toString()), 1575255L, observedAt)

        assertThat(obs.teams?.home?.name).isNull()
        assertThat(obs.teams?.home?.id).isEqualTo(162L)
        assertThat(obs.events!!.first().kind).isEqualTo(EventKind.OTHER)
        assertThat(obs.events!!.first().minute).isNull()
        assertThat(obs.events).hasSize(17)
    }
}
