package com.footballay.core.infra.precheck.quality

import com.footballay.core.infra.precheck.evaluate.PrecheckEvaluator
import com.footballay.core.infra.precheck.evaluate.PrecheckReport
import com.footballay.core.infra.precheck.evaluate.TimelineEntry
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckProvider.API_SPORTS
import com.footballay.core.infra.precheck.model.PrecheckProvider.SPORTMONKS
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.EventObs
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.observation.LineupPlayerObs
import com.footballay.core.infra.precheck.observation.MetricValue
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.observation.ScorePair
import com.footballay.core.infra.precheck.observation.Side
import com.footballay.core.infra.precheck.observation.TeamLineupObs
import java.time.Instant

/**
 * 20:00 킥오프 경기 하나를 evaluator로 판정한 리포트입니다. 기대값은 아래 시각에서 바로 계산됩니다.
 * - 라인업: SM 확정 18:55(65분 전), AS 최초 19:35(25분 전)
 * - 시작: SM 20:00:30, AS 20:01:00 → 30초 / 1-0 골: SM 20:13:00, AS 20:14:30 → 90초 / 종료: SM 21:50:00, AS 21:50:30 → 30초
 * - 통계: SM은 점유율·코너만, AS는 슈팅까지 / 종료 후 AS만 22:20:30에 코너가 바뀜 → 수렴 SM 0분, AS 30분
 */
object PrecheckReportFixture {
    val kickoff: Instant = Instant.parse("2026-12-14T20:00:00Z")

    fun report(): PrecheckReport = PrecheckEvaluator.evaluate(kickoff, entries())

    private fun entries(): List<TimelineEntry> {
        val goal = EventObs(EventKind.GOAL, "GOAL", 12, null, Side.HOME, 9L, "Kane", null, null, providerEventId = 12L)
        val smStats = stats(CanonicalMetric.POSSESSION_PCT to 50.0, CanonicalMetric.CORNERS to 5.0)
        val asStats =
            stats(
                CanonicalMetric.POSSESSION_PCT to 50.0,
                CanonicalMetric.CORNERS to 5.0,
                CanonicalMetric.SHOTS_TOTAL to 7.0,
            )
        val asLateStats =
            stats(
                CanonicalMetric.POSSESSION_PCT to 50.0,
                CanonicalMetric.CORNERS to 6.0,
                CanonicalMetric.SHOTS_TOTAL to 7.0,
            )
        return listOf(
            entry(SPORTMONKS, "18:55:00", PrecheckPhase.PRE, obs(SPORTMONKS, lineups = lineups(), confirmed = true)),
            entry(API_SPORTS, "18:55:00", PrecheckPhase.PRE, obs(API_SPORTS)),
            entry(API_SPORTS, "19:35:00", PrecheckPhase.PRE, obs(API_SPORTS, lineups = lineups())),
            entry(
                SPORTMONKS,
                "20:00:30",
                PrecheckPhase.LIVE,
                obs(SPORTMONKS, NormalizedStatus.LIVE_1H, 1, 0 to 0, stats = smStats),
            ),
            entry(
                API_SPORTS,
                "20:01:00",
                PrecheckPhase.LIVE,
                obs(API_SPORTS, NormalizedStatus.LIVE_1H, 1, 0 to 0, stats = asStats),
            ),
            entry(
                SPORTMONKS,
                "20:13:00",
                PrecheckPhase.LIVE,
                obs(SPORTMONKS, NormalizedStatus.LIVE_1H, 13, 1 to 0, listOf(goal), smStats),
            ),
            entry(
                API_SPORTS,
                "20:14:30",
                PrecheckPhase.LIVE,
                obs(
                    API_SPORTS,
                    NormalizedStatus.LIVE_1H,
                    14,
                    1 to 0,
                    listOf(goal.copy(providerEventId = null)),
                    asStats,
                ),
            ),
            entry(
                SPORTMONKS,
                "21:50:00",
                PrecheckPhase.LIVE,
                obs(SPORTMONKS, NormalizedStatus.FINISHED, 90, 1 to 0, listOf(goal), smStats),
            ),
            entry(
                API_SPORTS,
                "21:50:30",
                PrecheckPhase.LIVE,
                obs(
                    API_SPORTS,
                    NormalizedStatus.FINISHED,
                    90,
                    1 to 0,
                    listOf(goal.copy(providerEventId = null)),
                    asStats,
                ),
            ),
            entry(
                API_SPORTS,
                "22:20:30",
                PrecheckPhase.POST,
                obs(
                    API_SPORTS,
                    NormalizedStatus.FINISHED,
                    90,
                    1 to 0,
                    listOf(goal.copy(providerEventId = null)),
                    asLateStats,
                ),
            ),
        )
    }

    private fun entry(
        provider: PrecheckProvider,
        time: String,
        phase: PrecheckPhase,
        observation: FixtureObservation,
    ) = TimelineEntry(
        provider,
        phase,
        Instant.parse("2026-12-14T${time}Z"),
        if (provider == SPORTMONKS) 400 else 300,
        200,
        null,
        if (provider == SPORTMONKS) 150 else null,
        observation.hashCode().toString(),
        observation,
    )

    private fun obs(
        provider: PrecheckProvider,
        status: NormalizedStatus = NormalizedStatus.NOT_STARTED,
        minute: Int? = null,
        score: Pair<Int, Int>? = null,
        events: List<EventObs>? = null,
        stats: Map<Side, Map<CanonicalMetric, MetricValue>>? = null,
        lineups: List<TeamLineupObs>? = null,
        confirmed: Boolean? = null,
    ) = FixtureObservation(
        provider = provider,
        providerFixtureId = 1L,
        observedAt = kickoff,
        includeSet = null,
        status = status,
        rawStatus = status.name,
        minute = minute,
        scheduledKickoffAt = kickoff,
        actualKickoffAt = null,
        secondHalfStartAt = null,
        teams = null,
        score = score?.let { ScorePair(it.first, it.second) },
        lineups = lineups,
        events = events,
        teamStats = stats,
        playerStats = null,
        lineupConfirmed = confirmed,
    )

    private fun stats(vararg values: Pair<CanonicalMetric, Double>): Map<Side, Map<CanonicalMetric, MetricValue>> =
        Side.entries.associateWith { values.associate { (metric, value) -> metric to MetricValue(value) } }

    private fun lineups() =
        listOf(
            TeamLineupObs(Side.HOME, 1L, "4-3-3", players(1L..11L), players(21L..29L)),
            TeamLineupObs(Side.AWAY, 2L, "4-4-2", players(101L..111L), players(121L..129L)),
        )

    private fun players(ids: LongRange) = ids.map { LineupPlayerObs(it, "p$it", 1, "M", null) }
}
