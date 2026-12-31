package com.footballay.core.infra.precheck.source.sportmonks

import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.MetricValue
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.observation.ScorePair
import com.footballay.core.infra.precheck.observation.Side
import com.footballay.core.infra.precheck.source.PrecheckTestJson
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant

/** 실측 응답(2026-12-13 Werder Bremen vs Leverkusen 종료, 2026-12-14 PL 경기 전)으로 검증합니다. */
class SmObservationMapperTest {
    private val observedAt = Instant.parse("2026-12-14T10:41:00Z")

    private fun load(name: String): SmFixture =
        requireNotNull(
            PrecheckTestJson.objectMapper
                .readValue(PrecheckTestJson.read(name), SmFixtureResponse::class.java)
                .data,
        )

    @Test
    @DisplayName("종료 경기 FULL 응답에서 상태, 실제 킥오프, 스코어, 팀을 읽는다")
    fun mapsFinishedFixtureHeader() {
        val obs =
            SmObservationMapper.map(
                load("sm_fixture_19735082_ft.json"),
                observedAt,
                SportmonksObservationSource.INCLUDE_FULL,
            )

        assertThat(obs.provider).isEqualTo(PrecheckProvider.SPORTMONKS)
        assertThat(obs.providerFixtureId).isEqualTo(19735082L)
        assertThat(obs.status).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(obs.rawStatus).isEqualTo("5")
        assertThat(obs.scheduledKickoffAt).isEqualTo(Instant.ofEpochSecond(1797186600))
        assertThat(obs.actualKickoffAt).isEqualTo(Instant.ofEpochSecond(1797186674))
        assertThat(obs.secondHalfStartAt).isEqualTo(Instant.ofEpochSecond(1797190597))
        assertThat(obs.minute).isEqualTo(92)
        assertThat(obs.score).isEqualTo(ScorePair(home = 0, away = 3))
        assertThat(obs.teams?.home?.name).isEqualTo("Werder Bremen")
        assertThat(obs.teams?.away?.id).isEqualTo(3321L)
        assertThat(obs.lineupConfirmed).isTrue()
    }

    @Test
    @DisplayName("소수로 온 선수 통계와 null 포메이션을 예외 없이 읽는다")
    fun mapsFractionalPlayerStatsAndNullFormation() {
        val response =
            PrecheckTestJson.objectMapper.readValue(
                """
                {"data": {
                  "id": 1, "state_id": 2,
                  "participants": [
                    {"id": 10, "name": "H", "meta": {"location": "home"}},
                    {"id": 20, "name": "A", "meta": {"location": "away"}}
                  ],
                  "metadata": [{"type_id": 159, "values": {"home": null, "away": "4-3-3"}}],
                  "lineups": [
                    {"id": 1, "team_id": 10, "player_id": 100, "type_id": 11, "player_name": "P",
                     "details": [{"type_id": 119, "data": {"value": 45.5}}]},
                    {"id": 2, "team_id": 20, "player_id": 200, "type_id": 11, "player_name": "Q"}
                  ]
                }}
                """.trimIndent(),
                SmFixtureResponse::class.java,
            )

        val obs =
            SmObservationMapper.map(
                requireNotNull(response.data),
                observedAt,
                SportmonksObservationSource.INCLUDE_FULL,
            )

        assertThat(obs.playerStats?.single()?.minutes).isEqualTo(45)
        assertThat(obs.lineups?.map { it.formation }).containsExactly(null, "4-3-3")
    }

    @Test
    @DisplayName("이벤트는 id를 유지하고, 교체는 player=IN, related=OUT 그대로 옮긴다")
    fun mapsEvents() {
        val obs =
            SmObservationMapper.map(
                load("sm_fixture_19735082_ft.json"),
                observedAt,
                SportmonksObservationSource.INCLUDE_FULL,
            )
        val events = requireNotNull(obs.events)

        assertThat(events).hasSize(16)
        assertThat(events.count { it.kind == EventKind.GOAL }).isEqualTo(3)
        assertThat(events.count { it.kind == EventKind.SUBSTITUTION }).isEqualTo(8)
        assertThat(events.count { it.kind == EventKind.YELLOW_RED_CARD }).isEqualTo(1)
        assertThat(events).allSatisfy { assertThat(it.providerEventId).isNotNull() }

        val firstSub = events.first { it.providerEventId == 158981537L }
        assertThat(firstSub.side).isEqualTo(Side.HOME)
        assertThat(firstSub.playerName).isEqualTo("Senne Lynen")
        assertThat(firstSub.relatedPlayerName).isEqualTo("Youri Regeer")

        val firstGoal = events.first { it.providerEventId == 158981476L }
        assertThat(firstGoal.side).isEqualTo(Side.AWAY)
        assertThat(firstGoal.minute).isEqualTo(26)
        assertThat(firstGoal.relatedPlayerName).isEqualTo("Moussa Diaby")
    }

    @Test
    @DisplayName("무료 플랜에 없는 팀 패스 지표는 선수 details 합으로 파생하고 derived로 표시한다")
    fun derivesTeamPassesFromPlayerDetails() {
        val obs =
            SmObservationMapper.map(
                load("sm_fixture_19735082_ft.json"),
                observedAt,
                SportmonksObservationSource.INCLUDE_FULL,
            )
        val home = requireNotNull(obs.teamStats).getValue(Side.HOME)
        val away = requireNotNull(obs.teamStats).getValue(Side.AWAY)

        assertThat(home[CanonicalMetric.POSSESSION_PCT]).isEqualTo(MetricValue(40.0))
        assertThat(away[CanonicalMetric.POSSESSION_PCT]).isEqualTo(MetricValue(60.0))
        assertThat(away[CanonicalMetric.YELLOW_CARDS]).isEqualTo(MetricValue(2.0))

        assertThat(away[CanonicalMetric.PASSES_TOTAL]).isEqualTo(MetricValue(632.0, derived = true))
        assertThat(away[CanonicalMetric.PASSES_ACCURATE]).isEqualTo(MetricValue(578.0, derived = true))
        assertThat(away.getValue(CanonicalMetric.PASS_ACCURACY_PCT).value).isCloseTo(91.46, Offset.offset(0.01))
        assertThat(home[CanonicalMetric.PASSES_TOTAL]).isEqualTo(MetricValue(411.0, derived = true))

        // 무료 플랜에서 오지 않는 지표는 0으로 채우지 않는다
        assertThat(home).doesNotContainKeys(CanonicalMetric.SHOTS_TOTAL, CanonicalMetric.SHOTS_ON_TARGET)
    }

    @Test
    @DisplayName("라인업과 선수 통계: 선발 11, 벤치, 포메이션, 출전 선수만 통계 보유")
    fun mapsLineupsAndPlayerStats() {
        val obs =
            SmObservationMapper.map(
                load("sm_fixture_19735082_ft.json"),
                observedAt,
                SportmonksObservationSource.INCLUDE_FULL,
            )
        val lineups = requireNotNull(obs.lineups)

        assertThat(lineups).hasSize(2)
        assertThat(lineups).allSatisfy { assertThat(it.starters).hasSize(11) }
        assertThat(lineups.sumOf { it.bench.size }).isEqualTo(18)
        assertThat(lineups.first { it.side == Side.HOME }.formation).isEqualTo("4-2-3-1")

        val playerStats = requireNotNull(obs.playerStats)
        assertThat(playerStats).hasSize(30)
        val kofane = playerStats.first { it.playerId == 37912237L }
        assertThat(kofane.side).isEqualTo(Side.AWAY)
        assertThat(kofane.minutes).isEqualTo(90)
        assertThat(kofane.rating).isEqualTo(7.46)
        assertThat(kofane.goals).isEqualTo(1)
    }

    @Test
    @DisplayName("PRE 응답: 요청하지 않은 섹션은 null, 라인업은 공개·확정 상태로 읽는다")
    fun mapsPreMatchLightResponse() {
        val obs =
            SmObservationMapper.map(
                load("sm_fixture_19722060_pre.json"),
                observedAt,
                SportmonksObservationSource.INCLUDE_PRE,
            )

        assertThat(obs.status).isEqualTo(NormalizedStatus.NOT_STARTED)
        assertThat(obs.actualKickoffAt).isNull()
        assertThat(obs.minute).isNull()
        assertThat(obs.score).isNull()
        assertThat(obs.events).isNull()
        assertThat(obs.teamStats).isNull()
        assertThat(obs.playerStats).isNull()
        assertThat(obs.lineupConfirmed).isTrue()

        val lineups = requireNotNull(obs.lineups)
        assertThat(lineups.map { it.side }).containsExactlyInAnyOrder(Side.HOME, Side.AWAY)
        assertThat(lineups).allSatisfy {
            assertThat(it.starters).hasSize(11)
            assertThat(it.bench).hasSize(9)
        }
        assertThat(lineups.first { it.side == Side.HOME }.formation).isEqualTo("3-4-2-1")
    }

    @Test
    @DisplayName("state id 정규화: 진행·종료·미지 id")
    fun normalizesStateIds() {
        assertThat(SmObservationMapper.normalizeStatus(2)).isEqualTo(NormalizedStatus.LIVE_1H)
        assertThat(SmObservationMapper.normalizeStatus(22)).isEqualTo(NormalizedStatus.LIVE_2H)
        assertThat(SmObservationMapper.normalizeStatus(8)).isEqualTo(NormalizedStatus.FINISHED)
        assertThat(SmObservationMapper.normalizeStatus(26)).isEqualTo(NormalizedStatus.NOT_STARTED)
        assertThat(SmObservationMapper.normalizeStatus(19)).isEqualTo(NormalizedStatus.UNKNOWN)
        assertThat(SmObservationMapper.normalizeStatus(null)).isEqualTo(NormalizedStatus.UNKNOWN)
    }
}
