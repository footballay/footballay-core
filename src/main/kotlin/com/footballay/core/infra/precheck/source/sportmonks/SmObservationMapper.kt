package com.footballay.core.infra.precheck.source.sportmonks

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

/** Sportmonks fixture 응답 → [FixtureObservation]. 순수 함수입니다. */
object SmObservationMapper {
    private const val SCORE_CURRENT = 1525
    private const val PERIOD_FIRST_HALF = 1
    private const val PERIOD_SECOND_HALF = 2
    private const val LINEUP_STARTER = 11
    private const val LINEUP_BENCH = 12
    private const val META_FORMATION = 159
    private const val META_LINEUP_CONFIRMED = 572

    private const val DETAIL_PASSES = 80
    private const val DETAIL_ACCURATE_PASSES = 116
    private const val DETAIL_RATING = 118
    private const val DETAIL_MINUTES = 119
    private const val DETAIL_GOALS = 52
    private const val DETAIL_ASSISTS = 79

    private val TEAM_STAT_TYPES =
        mapOf(
            45 to CanonicalMetric.POSSESSION_PCT,
            42 to CanonicalMetric.SHOTS_TOTAL,
            86 to CanonicalMetric.SHOTS_ON_TARGET,
            34 to CanonicalMetric.CORNERS,
            56 to CanonicalMetric.FOULS,
            51 to CanonicalMetric.OFFSIDES,
            84 to CanonicalMetric.YELLOW_CARDS,
            83 to CanonicalMetric.RED_CARDS,
            57 to CanonicalMetric.SAVES,
            80 to CanonicalMetric.PASSES_TOTAL,
            81 to CanonicalMetric.PASSES_ACCURATE,
            82 to CanonicalMetric.PASS_ACCURACY_PCT,
        )

    private val EVENT_KINDS =
        mapOf(
            14 to EventKind.GOAL,
            15 to EventKind.OWN_GOAL,
            16 to EventKind.PENALTY_GOAL,
            17 to EventKind.MISSED_PENALTY,
            18 to EventKind.SUBSTITUTION,
            19 to EventKind.YELLOW_CARD,
            20 to EventKind.RED_CARD,
            21 to EventKind.YELLOW_RED_CARD,
            10 to EventKind.VAR,
            1697 to EventKind.VAR,
        )

    fun map(
        fixture: SmFixture,
        observedAt: Instant,
        includeSet: String?,
    ): FixtureObservation {
        val sideByTeamId = sideByTeamId(fixture.participants)
        val detailsRequested =
            includeSet?.split(';')?.contains("lineups.details") ?: fixture.lineups.orEmpty().any { it.details != null }
        val playerStats = if (detailsRequested) playerStats(fixture.lineups.orEmpty(), sideByTeamId) else null

        return FixtureObservation(
            provider = PrecheckProvider.SPORTMONKS,
            providerFixtureId = fixture.id,
            observedAt = observedAt,
            includeSet = includeSet,
            status = normalizeStatus(fixture.stateId),
            rawStatus = fixture.stateId?.toString(),
            minute = currentMinute(fixture.periods),
            scheduledKickoffAt = fixture.startingAtTimestamp?.let(Instant::ofEpochSecond),
            actualKickoffAt = periodStart(fixture.periods, PERIOD_FIRST_HALF),
            secondHalfStartAt = periodStart(fixture.periods, PERIOD_SECOND_HALF),
            teams = fixture.participants?.let { teams(it) },
            score = fixture.scores?.let { score(it) },
            lineups = fixture.lineups?.let { lineups(it, sideByTeamId, fixture.metadata) },
            events = fixture.events?.map { event(it, sideByTeamId) },
            teamStats = fixture.statistics?.let { teamStats(it, sideByTeamId, playerStats) },
            playerStats = playerStats,
            lineupConfirmed =
                fixture.metadata
                    ?.firstOrNull { it.typeId == META_LINEUP_CONFIRMED }
                    ?.values
                    ?.get("confirmed")
                    ?.takeIf { it.isBoolean }
                    ?.booleanValue(),
        )
    }

    /** 01 문서 §6 정규화 상태 매핑표. */
    fun normalizeStatus(stateId: Int?): NormalizedStatus =
        when (stateId) {
            1, 13, 26 -> NormalizedStatus.NOT_STARTED
            2 -> NormalizedStatus.LIVE_1H
            3 -> NormalizedStatus.HT
            22 -> NormalizedStatus.LIVE_2H
            4, 21, 25 -> NormalizedStatus.BREAK_ET
            6, 23 -> NormalizedStatus.LIVE_ET
            9 -> NormalizedStatus.PEN
            5, 7, 8, 14, 17 -> NormalizedStatus.FINISHED
            10 -> NormalizedStatus.POSTPONED
            12, 20 -> NormalizedStatus.CANCELLED
            15 -> NormalizedStatus.ABANDONED
            11, 18 -> NormalizedStatus.SUSPENDED
            16 -> NormalizedStatus.DELAYED
            else -> NormalizedStatus.UNKNOWN
        }

    private fun sideByTeamId(participants: List<SmParticipant>?): Map<Long, Side> =
        participants
            .orEmpty()
            .mapNotNull { p -> locationToSide(p.meta?.location)?.let { p.id to it } }
            .toMap()

    private fun locationToSide(location: String?): Side? =
        when (location) {
            "home" -> Side.HOME
            "away" -> Side.AWAY
            else -> null
        }

    private fun teams(participants: List<SmParticipant>): TeamPair {
        fun at(side: Side) =
            participants
                .firstOrNull { locationToSide(it.meta?.location) == side }
                ?.let { TeamObs(id = it.id, name = it.name) }
        return TeamPair(home = at(Side.HOME), away = at(Side.AWAY))
    }

    private fun currentMinute(periods: List<SmPeriod>?): Int? =
        periods
            ?.filter { it.started != null }
            ?.maxByOrNull { it.sortOrder ?: it.typeId }
            ?.minutes

    private fun periodStart(
        periods: List<SmPeriod>?,
        typeId: Int,
    ): Instant? = periods?.firstOrNull { it.typeId == typeId }?.started?.let(Instant::ofEpochSecond)

    /** CURRENT(1525)만 읽습니다. 아직 없으면 null입니다. */
    private fun score(scores: List<SmScore>): ScorePair? {
        val current = scores.filter { it.typeId == SCORE_CURRENT }
        if (current.isEmpty()) return null

        fun goals(side: Side) = current.firstOrNull { locationToSide(it.score?.participant) == side }?.score?.goals
        return ScorePair(home = goals(Side.HOME), away = goals(Side.AWAY))
    }

    private fun lineups(
        lineups: List<SmLineup>,
        sideByTeamId: Map<Long, Side>,
        metadata: List<SmMetadata>?,
    ): List<TeamLineupObs> {
        val formations = metadata?.firstOrNull { it.typeId == META_FORMATION }?.values
        return lineups
            .groupBy { it.teamId }
            .map { (teamId, players) ->
                val side = teamId?.let { sideByTeamId[it] }
                TeamLineupObs(
                    side = side,
                    teamId = teamId,
                    formation =
                        side?.let {
                            formations?.get(it.name.lowercase())?.takeIf { node ->
                                node.isString
                            }?.stringValue()
                        },
                    starters = players.filter { it.typeId == LINEUP_STARTER }.map { lineupPlayer(it) },
                    bench = players.filter { it.typeId == LINEUP_BENCH }.map { lineupPlayer(it) },
                )
            }
    }

    private fun lineupPlayer(lineup: SmLineup) =
        LineupPlayerObs(
            playerId = lineup.playerId,
            name = lineup.playerName,
            jerseyNumber = lineup.jerseyNumber,
            position = lineup.positionId?.toString(),
            grid = lineup.formationField,
        )

    private fun event(
        event: SmEvent,
        sideByTeamId: Map<Long, Side>,
    ) = EventObs(
        kind = EVENT_KINDS[event.typeId] ?: EventKind.OTHER,
        rawType = event.typeId?.toString() ?: "",
        minute = event.minute,
        extraMinute = event.extraMinute,
        side = event.participantId?.let { sideByTeamId[it] },
        playerId = event.playerId,
        playerName = event.playerName,
        relatedPlayerId = event.relatedPlayerId,
        relatedPlayerName = event.relatedPlayerName,
        providerEventId = event.id,
    )

    /** details가 비어 있는 선수(미출전 벤치)는 넣지 않습니다. */
    private fun playerStats(
        lineups: List<SmLineup>,
        sideByTeamId: Map<Long, Side>,
    ): List<PlayerStatObs> =
        lineups
            .filter { !it.details.isNullOrEmpty() }
            .map { lineup ->
                val byType = lineup.details.orEmpty().associateBy({ it.typeId }, { it.data?.value })

                // Jackson 3의 intValue()는 소수값에 예외를 던지므로 Number로 바꿔 읽습니다.
                fun number(typeId: Int): Number? = byType[typeId]?.takeIf { it.isNumber }?.numberValue()
                PlayerStatObs(
                    side = lineup.teamId?.let { sideByTeamId[it] },
                    playerId = lineup.playerId,
                    name = lineup.playerName,
                    minutes = number(DETAIL_MINUTES)?.toInt(),
                    rating = number(DETAIL_RATING)?.toDouble(),
                    passesTotal = number(DETAIL_PASSES)?.toInt(),
                    passesAccurate = number(DETAIL_ACCURATE_PASSES)?.toInt(),
                    goals = number(DETAIL_GOALS)?.toInt(),
                    assists = number(DETAIL_ASSISTS)?.toInt(),
                )
            }

    /**
     * 팀 통계를 그대로 옮기고, 무료 플랜에서 오지 않는 팀 패스 지표(80/81/82)는 선수 합으로 파생합니다.
     */
    private fun teamStats(
        statistics: List<SmTeamStatistic>,
        sideByTeamId: Map<Long, Side>,
        playerStats: List<PlayerStatObs>?,
    ): Map<Side, Map<CanonicalMetric, MetricValue>> {
        val result = Side.entries.associateWith { mutableMapOf<CanonicalMetric, MetricValue>() }
        statistics.forEach { stat ->
            val metric = TEAM_STAT_TYPES[stat.typeId] ?: return@forEach
            val side = stat.participantId?.let { sideByTeamId[it] } ?: locationToSide(stat.location) ?: return@forEach
            val value = stat.data?.value?.takeIf { it.isNumber }?.doubleValue() ?: return@forEach
            result.getValue(side)[metric] = MetricValue(value)
        }
        if (playerStats != null) {
            Side.entries.forEach { side -> derivePasses(result.getValue(side), playerStats.filter { it.side == side }) }
        }
        return result
    }

    private fun derivePasses(
        stats: MutableMap<CanonicalMetric, MetricValue>,
        players: List<PlayerStatObs>,
    ) {
        val total = players.mapNotNull { it.passesTotal }.takeIf { it.isNotEmpty() }?.sum()
        val accurate = players.mapNotNull { it.passesAccurate }.takeIf { it.isNotEmpty() }?.sum()
        if (total != null && CanonicalMetric.PASSES_TOTAL !in stats) {
            stats[CanonicalMetric.PASSES_TOTAL] = MetricValue(total.toDouble(), derived = true)
        }
        if (accurate != null && CanonicalMetric.PASSES_ACCURATE !in stats) {
            stats[CanonicalMetric.PASSES_ACCURATE] = MetricValue(accurate.toDouble(), derived = true)
        }
        if (total != null && total > 0 && accurate != null && CanonicalMetric.PASS_ACCURACY_PCT !in stats) {
            stats[CanonicalMetric.PASS_ACCURACY_PCT] = MetricValue(accurate * 100.0 / total, derived = true)
        }
    }
}
