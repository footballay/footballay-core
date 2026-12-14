package com.footballay.core.infra.precheck.source.apisports

import com.footballay.core.infra.apisports.shared.fetch.response.ApiSportsFixture
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.EventObs
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.observation.LineupPlayerObs
import com.footballay.core.infra.precheck.observation.MetricValue
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.observation.PlayerStatObs
import com.footballay.core.infra.precheck.observation.ScorePair
import com.footballay.core.infra.precheck.observation.Side
import com.footballay.core.infra.precheck.observation.TeamLineupObs
import com.footballay.core.infra.precheck.observation.TeamObs
import com.footballay.core.infra.precheck.observation.TeamPair
import java.time.Instant

/**
 * ApiSports fixture 응답 → [FixtureObservation]. 순수 함수입니다.
 * ApiSports는 섹션을 고를 수 없으므로 목록 필드는 항상 "요청함"(빈 목록 가능)입니다.
 */
object AsObservationMapper {
    private val TEAM_STAT_TYPES =
        mapOf(
            "Ball Possession" to CanonicalMetric.POSSESSION_PCT,
            "Total Shots" to CanonicalMetric.SHOTS_TOTAL,
            "Shots on Goal" to CanonicalMetric.SHOTS_ON_TARGET,
            "Corner Kicks" to CanonicalMetric.CORNERS,
            "Fouls" to CanonicalMetric.FOULS,
            "Offsides" to CanonicalMetric.OFFSIDES,
            "Yellow Cards" to CanonicalMetric.YELLOW_CARDS,
            "Red Cards" to CanonicalMetric.RED_CARDS,
            "Goalkeeper Saves" to CanonicalMetric.SAVES,
            "Total passes" to CanonicalMetric.PASSES_TOTAL,
            "Passes accurate" to CanonicalMetric.PASSES_ACCURATE,
            "Passes %" to CanonicalMetric.PASS_ACCURACY_PCT,
        )

    fun map(
        single: ApiSportsFixture.Single,
        observedAt: Instant,
    ): FixtureObservation {
        val homeId = single.teams.home.id
        val awayId = single.teams.away.id

        fun sideOf(teamId: Long?): Side? =
            when {
                teamId == null -> null
                teamId == homeId -> Side.HOME
                teamId == awayId -> Side.AWAY
                else -> null
            }

        return FixtureObservation(
            provider = PrecheckProvider.API_SPORTS,
            providerFixtureId = single.fixture.id,
            observedAt = observedAt,
            includeSet = null,
            status = normalizeStatus(single.fixture.status.short),
            rawStatus = single.fixture.status.short,
            minute = single.fixture.status.elapsed,
            scheduledKickoffAt = Instant.ofEpochSecond(single.fixture.timestamp),
            actualKickoffAt = epochOrNull(single.fixture.periods.first),
            secondHalfStartAt = epochOrNull(single.fixture.periods.second),
            teams =
                TeamPair(
                    home = TeamObs(id = homeId, name = single.teams.home.name),
                    away = TeamObs(id = awayId, name = single.teams.away.name),
                ),
            score =
                ScorePair(home = single.goals.home, away = single.goals.away).takeIf {
                    it.home != null ||
                        it.away != null
                },
            lineups = single.lineups.map { lineup(it, sideOf(it.team.id)) },
            events = single.events.map { event(it, sideOf(it.team.id)) },
            teamStats = teamStats(single.statistics, ::sideOf),
            playerStats = single.players.flatMap { team -> team.players.map { playerStat(it, sideOf(team.team.id)) } },
            lineupConfirmed = null,
        )
    }

    /** 01 문서 §6 정규화 상태 매핑표. */
    fun normalizeStatus(short: String?): NormalizedStatus =
        when (short) {
            "NS", "TBD" -> NormalizedStatus.NOT_STARTED
            "1H" -> NormalizedStatus.LIVE_1H
            "HT" -> NormalizedStatus.HT
            "2H" -> NormalizedStatus.LIVE_2H
            "BT" -> NormalizedStatus.BREAK_ET
            "ET" -> NormalizedStatus.LIVE_ET
            "P" -> NormalizedStatus.PEN
            "FT", "AET", "PEN", "AWD", "WO" -> NormalizedStatus.FINISHED
            "PST" -> NormalizedStatus.POSTPONED
            "CANC" -> NormalizedStatus.CANCELLED
            "ABD" -> NormalizedStatus.ABANDONED
            "SUSP", "INT" -> NormalizedStatus.SUSPENDED
            else -> NormalizedStatus.UNKNOWN
        }

    /**
     * 기존 DTO의 `periods.first/second`는 non-null Long이라 응답의 null이 0으로 들어옵니다(실측: FT 후에도 null).
     * 0은 실제 시각일 수 없으므로 null로 되돌립니다.
     */
    private fun epochOrNull(epochSecond: Long): Instant? = epochSecond.takeIf { it > 0 }?.let(Instant::ofEpochSecond)

    private fun lineup(
        lineup: ApiSportsFixture.Single.Lineup,
        side: Side?,
    ) = TeamLineupObs(
        side = side,
        teamId = lineup.team.id,
        formation = lineup.formation,
        starters = lineup.startXI.map { lineupPlayer(it.player) },
        bench = lineup.substitutes.map { lineupPlayer(it.player) },
    )

    private fun lineupPlayer(player: ApiSportsFixture.Single.Lineup.LineupPlayer.Player) =
        LineupPlayerObs(
            playerId = player.id,
            name = player.name,
            jerseyNumber = player.number,
            position = player.pos,
            grid = player.grid,
        )

    private fun event(
        event: ApiSportsFixture.Single.Event,
        side: Side?,
    ) = EventObs(
        kind = eventKind(event.type, event.detail),
        rawType = "${event.type}/${event.detail}",
        minute = event.time.elapsed,
        extraMinute = event.time.extra,
        side = side,
        playerId = event.player?.id,
        playerName = event.player?.name,
        relatedPlayerId = event.assist?.id,
        relatedPlayerName = event.assist?.name,
        providerEventId = null,
    )

    private fun eventKind(
        type: String,
        detail: String,
    ): EventKind =
        when (type.lowercase()) {
            "goal" ->
                when (detail) {
                    "Own Goal" -> EventKind.OWN_GOAL
                    "Penalty" -> EventKind.PENALTY_GOAL
                    "Missed Penalty" -> EventKind.MISSED_PENALTY
                    else -> EventKind.GOAL
                }
            "card" ->
                when (detail) {
                    "Yellow Card" -> EventKind.YELLOW_CARD
                    "Red Card" -> EventKind.RED_CARD
                    "Second Yellow card" -> EventKind.YELLOW_RED_CARD
                    else -> EventKind.OTHER
                }
            "subst" -> EventKind.SUBSTITUTION
            "var" -> EventKind.VAR
            else -> EventKind.OTHER
        }

    /** 값이 null이거나 숫자로 읽을 수 없으면 키를 넣지 않습니다. "55%" → 55.0 */
    private fun teamStats(
        statistics: List<ApiSportsFixture.Single.TeamStatistics>,
        sideOf: (Long?) -> Side?,
    ): Map<Side, Map<CanonicalMetric, MetricValue>> {
        val result = Side.entries.associateWith { mutableMapOf<CanonicalMetric, MetricValue>() }
        statistics.forEach { team ->
            val side = sideOf(team.team.id) ?: return@forEach
            team.statistics.forEach { item ->
                val metric = TEAM_STAT_TYPES[item.type] ?: return@forEach
                val value = item.value?.removeSuffix("%")?.trim()?.toDoubleOrNull() ?: return@forEach
                result.getValue(side)[metric] = MetricValue(value)
            }
        }
        return result
    }

    /** `passes.accuracy`는 이름과 달리 정확한 패스 "수"입니다(실측 "26"). */
    private fun playerStat(
        player: ApiSportsFixture.Single.PlayerStatistics.Player,
        side: Side?,
    ): PlayerStatObs {
        val stat = player.statistics.firstOrNull()
        return PlayerStatObs(
            side = side,
            playerId = player.player.id,
            name = player.player.name,
            minutes = stat?.games?.minutes,
            rating = stat?.games?.rating?.toDoubleOrNull(),
            passesTotal = stat?.passes?.total,
            passesAccurate = stat?.passes?.accuracy?.toIntOrNull(),
            goals = stat?.goals?.total,
            assists = stat?.goals?.assists,
        )
    }
}
