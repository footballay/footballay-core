package com.footballay.core.infra.precheck.evaluate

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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant

class PrecheckEvaluatorTest {
    private val kickoff = Instant.parse("2026-12-14T20:00:00Z")

    @Test
    @DisplayName("G1: Sportmonks는 확정(confirmed) 시점, ApiSports는 최초 공개 시점을 비교하고 id null과 확정 이후 선발 변경을 센다")
    fun lineupTiming() {
        val predicted = lineups(homeIds = (1L..11L).toList())
        val official = lineups(homeIds = (1L..10L).toList() + 99L)
        val corrected = lineups(homeIds = (1L..10L).toList() + 77L)
        val entries =
            listOf(
                entry(SPORTMONKS, "18:35", PrecheckPhase.PRE, obs(SPORTMONKS, lineups = predicted, confirmed = false)),
                entry(SPORTMONKS, "18:55", PrecheckPhase.PRE, obs(SPORTMONKS, lineups = official, confirmed = true)),
                entry(SPORTMONKS, "19:20", PrecheckPhase.PRE, obs(SPORTMONKS, lineups = corrected, confirmed = true)),
                entry(API_SPORTS, "18:35", PrecheckPhase.PRE, obs(API_SPORTS, lineups = null)),
                entry(
                    API_SPORTS,
                    "19:00",
                    PrecheckPhase.PRE,
                    obs(
                        API_SPORTS,
                        lineups =
                            lineups(
                                homeIds =
                                    List(11) {
                                        null
                                    },
                            ),
                    ),
                ),
                entry(
                    API_SPORTS,
                    "19:05",
                    PrecheckPhase.PRE,
                    obs(API_SPORTS, lineups = lineups(homeIds = (1L..11L).toList())),
                ),
            )

        val report = PrecheckEvaluator.evaluate(kickoff, entries)

        val sm = report.providers.getValue(SPORTMONKS).lineup
        assertThat(sm.leadMinutes).isEqualTo(85)
        assertThat(sm.confirmedLeadMinutes).isEqualTo(65)
        // 예상 → 확정 전환(18:35 → 18:55)은 세지 않고, 확정 이후 정정(18:55 → 19:20)만 셉니다.
        assertThat(sm.starterChangesAfterOfficial).isEqualTo(1)
        val apiSports = report.providers.getValue(API_SPORTS).lineup
        assertThat(apiSports.leadMinutes).isEqualTo(60)
        assertThat(apiSports.idNullAtFirst).isEqualTo(Ratio(11, 40))
        assertThat(apiSports.idCompleteAt).isEqualTo(at("19:05"))
        assertThat(
            report.comparison.milestones.first {
                it.name == "lineupOfficialFirstSeen"
            }.diffSeconds,
        ).isEqualTo(300)
    }

    @Test
    @DisplayName("G2: 시작·골 반영 시점을 provider별로 잡고 상대 차이(AS − SM)를 낸다")
    fun liveTiming() {
        val goal = event(EventKind.GOAL, 12, Side.HOME, "Kane", 9L)
        val entries =
            listOf(
                entry(
                    SPORTMONKS,
                    "20:00:30",
                    PrecheckPhase.LIVE,
                    obs(
                        SPORTMONKS,
                        NormalizedStatus.LIVE_1H,
                        minute = 1,
                        score =
                            0 to 0,
                    ),
                ),
                entry(
                    API_SPORTS,
                    "20:00:30",
                    PrecheckPhase.LIVE,
                    obs(
                        API_SPORTS,
                        NormalizedStatus.NOT_STARTED,
                        score =
                            0 to 0,
                    ),
                ),
                entry(
                    API_SPORTS,
                    "20:01:30",
                    PrecheckPhase.LIVE,
                    obs(
                        API_SPORTS,
                        NormalizedStatus.LIVE_1H,
                        minute = 1,
                        score =
                            0 to 0,
                    ),
                ),
                entry(
                    SPORTMONKS,
                    "20:13:00",
                    PrecheckPhase.LIVE,
                    obs(SPORTMONKS, NormalizedStatus.LIVE_1H, minute = 13, score = 1 to 0, events = listOf(goal)),
                ),
                entry(
                    API_SPORTS,
                    "20:14:30",
                    PrecheckPhase.LIVE,
                    obs(
                        API_SPORTS,
                        NormalizedStatus.LIVE_1H,
                        minute = 14,
                        score = 1 to 0,
                        events = listOf(goal.copy(providerEventId = null)),
                    ),
                ),
            )

        val report = PrecheckEvaluator.evaluate(kickoff, entries)

        assertThat(report.providers.getValue(SPORTMONKS).live.liveStartLagSeconds).isEqualTo(30)
        assertThat(report.providers.getValue(API_SPORTS).live.liveStartLagSeconds).isEqualTo(90)
        assertThat(report.comparison.scoreStates.map { it.name to it.diffSeconds })
            .containsExactly("score 0-0" to 0L, "score 1-0" to 90L)
        assertThat(report.comparison.eventCountMilestones.single { it.name == "goals >= 1" }.diffSeconds).isEqualTo(90)
    }

    @Test
    @DisplayName("공통: 상태 역행, 교체 방향(라인업 기준)과 poll 사이 뒤바뀜, 누적 통계 감소, 스코어-골 불일치를 잡는다")
    fun issues() {
        val lineups = lineups(homeIds = (1L..11L).toList(), homeBench = listOf(20L))
        val subIn = event(EventKind.SUBSTITUTION, 60, Side.HOME, "p20", 20L, "p5", 5L)
        val subFlipped = event(EventKind.SUBSTITUTION, 60, Side.HOME, "p5", 5L, "p20", 20L)

        fun stats(shots: Double) = mapOf(Side.HOME to mapOf(CanonicalMetric.SHOTS_TOTAL to MetricValue(shots)))
        val entries =
            listOf(
                entry(
                    API_SPORTS,
                    "21:00",
                    PrecheckPhase.LIVE,
                    obs(
                        API_SPORTS,
                        NormalizedStatus.LIVE_2H,
                        lineups = lineups,
                        events = listOf(subIn),
                        teamStats = stats(8.0),
                        score =
                            1 to 0,
                    ),
                ),
                entry(
                    API_SPORTS,
                    "21:00:30",
                    PrecheckPhase.LIVE,
                    obs(
                        API_SPORTS,
                        NormalizedStatus.HT,
                        lineups = lineups,
                        events = listOf(subFlipped),
                        teamStats = stats(7.0),
                        score =
                            1 to 0,
                    ),
                ),
            )

        val issues = PrecheckEvaluator.evaluate(kickoff, entries).providers.getValue(API_SPORTS).issues

        assertThat(issues.statusRegressions).singleElement().asString().contains("LIVE_2H").contains("HT")
        assertThat(issues.substitutionDirectionFlips).hasSize(1)
        assertThat(
            issues.substitutionDirection,
        ).isEqualTo(SubstitutionDirection(total = 1, playerIsIn = 0, playerIsOut = 1, unknown = 0))
        assertThat(issues.cumulativeStatRegressions.onlyThisProvider)
            .singleElement()
            .asString()
            .contains("SHOTS_TOTAL.HOME 8.0 → 7.0")
        assertThat(issues.cumulativeStatRegressions.sharedWithOtherProvider).isEmpty()
        assertThat(issues.scoreEventMismatch).isEqualTo("score 1-0 vs goal events 0")
    }

    @Test
    @DisplayName("공통: 다른 provider도 5분 안에 같은 폭으로 줄인 누적 통계는 공통 정정으로, 한쪽만 줄면 그 provider만의 감소로 나눈다")
    fun sharedRegressions() {
        fun live(
            provider: PrecheckProvider,
            time: String,
            passes: Double,
            corners: Double,
        ) = entry(
            provider,
            time,
            PrecheckPhase.LIVE,
            obs(
                provider,
                NormalizedStatus.LIVE_1H,
                teamStats =
                    mapOf(
                        Side.AWAY to
                            mapOf(
                                CanonicalMetric.PASSES_TOTAL to MetricValue(passes),
                                CanonicalMetric.CORNERS to MetricValue(corners),
                            ),
                    ),
            ),
        )
        val entries =
            listOf(
                live(SPORTMONKS, "20:15:00", 683.0, 9.0),
                live(SPORTMONKS, "20:15:30", 682.0, 9.0),
                live(SPORTMONKS, "20:30:00", 690.0, 8.0),
                // 절대값은 달라도 같은 폭(−1)으로 30초 뒤에 줄었으므로 공통 정정입니다.
                live(API_SPORTS, "20:15:00", 693.0, 9.0),
                live(API_SPORTS, "20:16:00", 692.0, 9.0),
                // 같은 폭이지만 SM 감소와 29분 넘게 떨어져 있어 ApiSports만의 감소입니다.
                live(API_SPORTS, "20:40:00", 700.0, 9.0),
                live(API_SPORTS, "20:45:00", 699.0, 9.0),
            )

        val report = PrecheckEvaluator.evaluate(kickoff, entries)

        val sm = report.providers.getValue(SPORTMONKS).issues.cumulativeStatRegressions
        assertThat(sm.sharedWithOtherProvider).containsExactly("2026-12-14T20:15:30Z: PASSES_TOTAL.AWAY 683.0 → 682.0")
        assertThat(sm.onlyThisProvider).containsExactly("2026-12-14T20:30:00Z: CORNERS.AWAY 9.0 → 8.0")
        val apiSports = report.providers.getValue(API_SPORTS).issues.cumulativeStatRegressions
        assertThat(apiSports.sharedWithOtherProvider)
            .containsExactly("2026-12-14T20:16:00Z: PASSES_TOTAL.AWAY 693.0 → 692.0")
        assertThat(apiSports.onlyThisProvider).containsExactly("2026-12-14T20:45:00Z: PASSES_TOTAL.AWAY 700.0 → 699.0")
    }

    @Test
    @DisplayName("G3: 종료 관측 뒤 바뀐 항목의 수렴 시각과 패스 성공률 최초 등장 구간을 낸다")
    fun convergence() {
        fun stats(pct: Double?) =
            mapOf(
                Side.HOME to
                    buildMap {
                        put(CanonicalMetric.SHOTS_TOTAL, MetricValue(10.0))
                        pct?.let { put(CanonicalMetric.PASS_ACCURACY_PCT, MetricValue(it)) }
                    },
            )
        val entries =
            listOf(
                entry(
                    API_SPORTS,
                    "21:55",
                    PrecheckPhase.LIVE,
                    obs(API_SPORTS, NormalizedStatus.FINISHED, teamStats = stats(null)),
                    "h1",
                ),
                entry(
                    API_SPORTS,
                    "22:00",
                    PrecheckPhase.POST,
                    obs(API_SPORTS, NormalizedStatus.FINISHED, teamStats = stats(null)),
                    "h1",
                ),
                entry(
                    API_SPORTS,
                    "23:55",
                    PrecheckPhase.POST,
                    obs(API_SPORTS, NormalizedStatus.FINISHED, teamStats = stats(84.0)),
                    "h2",
                ),
            )

        val post = PrecheckEvaluator.evaluate(kickoff, entries).providers.getValue(API_SPORTS).post

        assertThat(post.passAccuracyFirstSeenPhase).isEqualTo("POST")
        assertThat(post.passAccuracyFirstSeenAt).isEqualTo(at("23:55"))
        assertThat(post.convergedAfterFinishMinutes).containsEntry("PASS_ACCURACY_PCT.HOME", 120L)
        assertThat(post.lastContentChangeAfterFinishMinutes).isEqualTo(120)
    }

    private fun at(time: String): Instant = Instant.parse("2026-12-14T${if (time.length == 5) "$time:00" else time}Z")

    private fun entry(
        provider: PrecheckProvider,
        time: String,
        phase: PrecheckPhase,
        observation: FixtureObservation?,
        hash: String? = null,
    ) = TimelineEntry(
        provider,
        phase,
        at(time),
        500,
        200,
        null,
        150,
        hash ?: observation.hashCode().toString(),
        observation,
    )

    private fun obs(
        provider: PrecheckProvider,
        status: NormalizedStatus = NormalizedStatus.NOT_STARTED,
        minute: Int? = null,
        score: Pair<Int, Int>? = null,
        lineups: List<TeamLineupObs>? = null,
        confirmed: Boolean? = null,
        events: List<EventObs>? = null,
        teamStats: Map<Side, Map<CanonicalMetric, MetricValue>>? = null,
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
        teamStats = teamStats,
        playerStats = null,
        lineupConfirmed = confirmed,
    )

    private fun lineups(
        homeIds: List<Long?>,
        homeBench: List<Long> = (21L..29L).toList(),
    ) = listOf(
        TeamLineupObs(
            Side.HOME,
            1L,
            "4-3-3",
            homeIds.mapIndexed {
                i,
                id,
                ->
                player(id, "p${id ?: "h$i"}")
            },
            homeBench.map { player(it, "p$it") },
        ),
        TeamLineupObs(
            Side.AWAY,
            2L,
            "4-4-2",
            (101L..111L).map { player(it, "p$it") },
            (121L..129L).map { player(it, "p$it") },
        ),
    )

    private fun player(
        id: Long?,
        name: String,
    ) = LineupPlayerObs(id, name, 1, "M", null)

    private fun event(
        kind: EventKind,
        minute: Int,
        side: Side,
        playerName: String,
        playerId: Long,
        relatedName: String? = null,
        relatedId: Long? = null,
    ) = EventObs(
        kind,
        kind.name,
        minute,
        null,
        side,
        playerId,
        playerName,
        relatedId,
        relatedName,
        providerEventId = minute.toLong(),
    )
}
