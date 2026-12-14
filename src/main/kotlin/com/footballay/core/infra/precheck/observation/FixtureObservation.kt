package com.footballay.core.infra.precheck.observation

import com.footballay.core.infra.precheck.model.PrecheckProvider
import java.time.Instant

/**
 * 두 provider 응답을 같은 모양으로 편 관측 1회분입니다.
 *
 * - 목록 필드의 `null`은 "이 관측에서 요청하지 않음", 빈 목록은 "요청했지만 없음"입니다.
 * - 팀 통계 map에 키가 없으면 값이 오지 않은 것입니다. 0으로 채우지 않습니다.
 * - id는 provider가 준 값을 그대로 둡니다(ApiSports의 0 id 포함). 판정은 evaluator가 합니다.
 */
data class FixtureObservation(
    val provider: PrecheckProvider,
    val providerFixtureId: Long,
    val observedAt: Instant,
    val includeSet: String?,
    val status: NormalizedStatus,
    val rawStatus: String?,
    val minute: Int?,
    val scheduledKickoffAt: Instant?,
    val actualKickoffAt: Instant?,
    val secondHalfStartAt: Instant?,
    val teams: TeamPair?,
    val score: ScorePair?,
    val lineups: List<TeamLineupObs>?,
    val events: List<EventObs>?,
    val teamStats: Map<Side, Map<CanonicalMetric, MetricValue>>?,
    val playerStats: List<PlayerStatObs>?,
    val lineupConfirmed: Boolean?,
)

enum class NormalizedStatus {
    NOT_STARTED,
    LIVE_1H,
    HT,
    LIVE_2H,
    BREAK_ET,
    LIVE_ET,
    PEN,
    FINISHED,
    POSTPONED,
    CANCELLED,
    ABANDONED,
    SUSPENDED,
    DELAYED,
    UNKNOWN,
}

enum class Side {
    HOME,
    AWAY,
}

data class TeamObs(
    val id: Long?,
    val name: String?,
)

data class TeamPair(
    val home: TeamObs?,
    val away: TeamObs?,
)

data class ScorePair(
    val home: Int?,
    val away: Int?,
)

data class TeamLineupObs(
    val side: Side?,
    val teamId: Long?,
    val formation: String?,
    val starters: List<LineupPlayerObs>,
    val bench: List<LineupPlayerObs>,
)

data class LineupPlayerObs(
    val playerId: Long?,
    val name: String?,
    val jerseyNumber: Int?,
    val position: String?,
    val grid: String?,
)

/**
 * 이벤트 1건입니다.
 *
 * 교체에서 `player`/`relatedPlayer`가 IN/OUT 중 무엇인지는 provider마다 다릅니다.
 * Sportmonks는 player = IN, related = OUT입니다. ApiSports는 경기마다 바뀔 수 있어(AS-CONS-1) 매퍼가 해석하지 않습니다.
 * 골의 `relatedPlayer`는 두 provider 모두 어시스트입니다.
 */
data class EventObs(
    val kind: EventKind,
    val rawType: String,
    val minute: Int?,
    val extraMinute: Int?,
    val side: Side?,
    val playerId: Long?,
    val playerName: String?,
    val relatedPlayerId: Long?,
    val relatedPlayerName: String?,
    val providerEventId: Long?,
)

enum class EventKind {
    GOAL,
    OWN_GOAL,
    PENALTY_GOAL,
    MISSED_PENALTY,
    SUBSTITUTION,
    YELLOW_CARD,
    RED_CARD,
    YELLOW_RED_CARD,
    VAR,
    OTHER,
}

enum class CanonicalMetric {
    POSSESSION_PCT,
    SHOTS_TOTAL,
    SHOTS_ON_TARGET,
    CORNERS,
    FOULS,
    OFFSIDES,
    YELLOW_CARDS,
    RED_CARDS,
    SAVES,
    PASSES_TOTAL,
    PASSES_ACCURATE,
    PASS_ACCURACY_PCT,
}

/** [derived]가 true면 provider가 준 팀 값이 아니라 선수 통계 합으로 만든 값입니다. */
data class MetricValue(
    val value: Double,
    val derived: Boolean = false,
)

data class PlayerStatObs(
    val side: Side?,
    val playerId: Long?,
    val name: String?,
    val minutes: Int?,
    val rating: Double?,
    val passesTotal: Int?,
    val passesAccurate: Int?,
    val goals: Int?,
    val assists: Int?,
)
