package com.footballay.core.domain.playerform.model

import com.fasterxml.jackson.annotation.JsonInclude
import java.time.Instant

/**
 * 폼을 계산하는 범위입니다. 지금은 리그 하나(현재 시즌)만 있습니다.
 *
 * [key] 는 `player_form.scope_key` 에 그대로 저장됩니다. 나중에 전체 대회 통합 범위(`ALL`)를 같은 칸에 넣을 수 있게
 * 리그를 FK 가 아니라 글자로 가리킵니다.
 */
data class FormScope(
    val leagueUid: String,
) {
    val key: String get() = "$LEAGUE_PREFIX$leagueUid"

    companion object {
        const val LEAGUE_PREFIX = "LEAGUE:"
    }
}

/**
 * 선수 한 명의 한 경기 기록입니다. 계산 재료이며, 팀 통계 일부를 같이 들고 있어 "깨진 경기" 판단에도 씁니다.
 *
 * 횟수 통계의 null 은 ApiSports 가 0 을 null 로 주는 경우가 많아 0 으로 봅니다.
 *
 * @property passesAccurate ApiSports 선수 `passes.accuracy`. 성공한 패스 수로 보고 [passesTotal] 로 나눠 비율을 냅니다.
 * @property teamStatsPresent 이 경기 팀 통계 행이 있는지
 * @property teamPasses 팀 통계의 패스 합
 */
data class FormAppearance(
    val fixtureId: Long,
    val kickoff: Instant,
    val teamId: Long,
    val playerId: Long,
    val position: String?,
    val minutes: Int,
    val rating: Double?,
    val goals: Int? = null,
    val assists: Int? = null,
    val shotsTotal: Int? = null,
    val shotsOnTarget: Int? = null,
    val keyPasses: Int? = null,
    val passesTotal: Int? = null,
    val passesAccurate: Int? = null,
    val tackles: Int? = null,
    val interceptions: Int? = null,
    val duelsTotal: Int? = null,
    val duelsWon: Int? = null,
    val dribblesSuccess: Int? = null,
    val saves: Int? = null,
    val teamStatsPresent: Boolean = true,
    val teamPasses: Int? = null,
) {
    val played: Boolean get() = minutes > 0
}

/** 한 팀의 한 경기. 제외 규칙은 이 단위로 판단합니다. */
data class TeamMatch(
    val fixtureId: Long,
    val teamId: Long,
    val kickoff: Instant,
    val appearances: List<FormAppearance>,
) {
    val teamStatsPresent: Boolean get() = appearances.all { it.teamStatsPresent }
    val teamPasses: Int? get() = appearances.firstNotNullOfOrNull { it.teamPasses }
}

/** 한 경기 또는 여러 경기 합계의 관측값. 비율 = [amount] / [exposure] */
data class Observation(
    val amount: Double,
    val exposure: Double,
) {
    val rate: Double? get() = if (exposure > 0) amount / exposure else null

    operator fun plus(other: Observation) = Observation(amount + other.amount, exposure + other.exposure)

    companion object {
        val EMPTY = Observation(0.0, 0.0)
    }
}

fun Iterable<Observation>.total(): Observation = fold(Observation.EMPTY, Observation::plus)

/**
 * 최근 N경기 지표 하나의 요약입니다. `player_form.stats` JSON 의 값 하나가 됩니다.
 *
 * - 횟수 지표: [total], [per90]
 * - 비율 지표: [total](성공), [attempts](시도), [ratio]. 경기별 비율의 평균이 아니라 합끼리 나눕니다.
 * - [pct]: 같은 리그, 같은 포지션, 노출 기준을 넘은 선수 중 백분위(0~100). 비교 대상이 없으면 null
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class MetricStat(
    val total: Int,
    val attempts: Int? = null,
    val per90: Double? = null,
    val ratio: Double? = null,
    val pct: Double? = null,
)

/** 계산 결과 한 줄. `player_form` 한 행에 대응합니다. */
data class PlayerForm(
    val playerId: Long,
    val teamId: Long,
    val position: String,
    val formScore: Double,
    val avgRating: Double?,
    val games: Int,
    val minutes: Int,
    val eligible: Boolean,
    val stats: Map<String, MetricStat>,
)

/**
 * 계산 조정값입니다. 실제 값은 yml(`footballay.player-form`)에서 옵니다.
 *
 * @property window 팀의 최근 몇 경기를 볼지
 * @property minMinutes 노출 기준: 이 시간 이상 뛴 경기만 센다
 * @property minGames 노출 기준: [minMinutes] 이상 뛴 경기가 이만큼 있어야 한다
 * @property provisionalHours 킥오프 후 이 시간이 지나지 않은 경기는 가채점이라 뺀다
 * @property staleTeamDays 마지막 경기가 이보다 오래된 팀은 뺀다. 0 이하면 끈다
 */
data class PlayerFormSettings(
    val window: Int = 5,
    val minMinutes: Int = 20,
    val minGames: Int = 2,
    val provisionalHours: Long = 24,
    val staleTeamDays: Long = 45,
    val kMin: Double = 1.0,
    val kMax: Double = 40.0,
    val zClamp: Double = 2.5,
    val minPlayersForPrior: Int = 10,
    val disabledMetrics: Set<String> = emptySet(),
    val highlightPercentile: Double = 90.0,
)

/** 계산 결과 요약. 다시 계산(저장)과 미리보기 응답에 같이 씁니다. */
data class FormRefreshReport(
    val scopeKey: String,
    val leagueSeasonId: Long,
    val computedAt: Instant,
    val loadedRows: Int,
    val unlinkedRows: Int,
    val duplicateRows: Int,
    val teamMatches: Int,
    val excludedTeamMatches: Map<String, Int>,
    val staleTeams: Int,
    val players: Int,
    val eligiblePlayers: Int,
    val prior: PriorSummary?,
    val elapsedMs: Long,
    val saved: Boolean,
)

data class PriorSummary(
    val mean: Double,
    val k: Double,
    val tau: Double,
    val source: String,
    val players: Int,
)
