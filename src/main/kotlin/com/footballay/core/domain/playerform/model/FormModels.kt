package com.footballay.core.domain.playerform.model

import java.time.Instant

/**
 * 한 경기의 선수 통계입니다. 원본(ApiSports)이 준 값을 그대로 담으므로 null 이 섞여 있습니다.
 *
 * ApiSports 는 0 회를 null 로 주는 일이 많습니다. null 을 0 으로 보고 선수 값을 더하면 팀 통계와 일치하므로,
 * 통계가 하나라도 있는 경기([provided])의 null 은 0 회로 해석합니다. 모든 값이 null 이면 통계가 오지 않은 경기입니다.
 * 이 해석은 집계([RecentStatsSummary])에서만 하고 저장 값은 바꾸지 않습니다.
 *
 * @property shots ApiSports `shots.total`. 막힌 슈팅은 들어가지 않습니다(팀 Total Shots 와 다름).
 * @property passesCompleted ApiSports `passes.accuracy`. 이름과 달리 비율이 아니라 성공한 패스 수입니다.
 */
data class MatchStats(
    val goals: Int? = null,
    val assists: Int? = null,
    val shots: Int? = null,
    val shotsOnTarget: Int? = null,
    val keyPasses: Int? = null,
    val tackles: Int? = null,
    val interceptions: Int? = null,
    val dribbles: Int? = null,
    val saves: Int? = null,
    val fouls: Int? = null,
    val passesCompleted: Int? = null,
    val passesAttempted: Int? = null,
    val duelsWon: Int? = null,
    val duelsTotal: Int? = null,
) {
    val provided: Boolean get() = this != NONE

    companion object {
        val NONE = MatchStats()
    }
}

/**
 * 선수 한 명의 한 경기 출전 기록입니다. 계산 재료이며, 팀 통계 일부를 같이 들고 있어 "깨진 경기" 판단에도 씁니다.
 *
 * @property leagueId 이 경기의 대회(리그, 컵). 폼은 대회별로 따로 냅니다.
 * @property teamId 이 경기에서 뛴 팀. 클럽과 국가대표, 이적 전후 팀이 여기서 갈립니다.
 * @property teamStatsPresent 이 경기 팀 통계 행이 있는지
 * @property teamPasses 팀 통계의 패스 합
 */
data class FormAppearance(
    val fixtureId: Long,
    val kickoff: Instant,
    val leagueId: Long,
    val teamId: Long,
    val playerId: Long,
    val position: String?,
    val minutes: Int,
    val rating: Double?,
    val stats: MatchStats = MatchStats.NONE,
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

/** 한 경기 또는 여러 경기 평점의 가중 합. 가중 평균 = [amount] / [exposure] */
data class Observation(
    val amount: Double,
    val exposure: Double,
) {
    val rate: Double? get() = if (exposure > 0) amount / exposure else null

    operator fun plus(other: Observation) = Observation(amount + other.amount, exposure + other.exposure)

    companion object {
        val EMPTY = Observation(0.0, 0.0)

        /** 평점 관측값: amount = rating × 분/90, exposure = 분/90. 뛰지 않았거나 평점이 없으면 null */
        fun ofRating(
            rating: Double?,
            minutes: Int,
        ): Observation? {
            if (rating == null || minutes <= 0) return null
            val games = minutes / 90.0
            return Observation(rating * games, games)
        }
    }
}

fun Iterable<Observation>.total(): Observation = fold(Observation.EMPTY, Observation::plus)

/**
 * 한 팀에서 뛴 한 선수의 한 대회 계산 결과입니다. `player_form` 한 행과 `player_recent_match_stats` 여러 행이 됩니다.
 *
 * @property formScore 같은 대회, 같은 포지션 안 상대 점수(평균 50). [eligible] 이 아니면 null 입니다. 비교할 근거가 부족하다는 뜻이지 0 점이 아닙니다.
 * @property avgRating 최근 경기의 출전 시간 가중 평균 평점
 * @property adjustedRating [avgRating] 을 표본이 적을수록 그 대회 평균 쪽으로 당긴 값. [formScore] 의 바로 앞 단계입니다.
 *   대회 전체가 선수끼리 비교할 수 없는 상태면 null
 * @property eligible 선수의 출전이 노출 기준을 넘고, 그 대회가 F 검정을 통과했는지
 * @property matches 계산에 쓴 그 대회 최근 경기. 최신순
 */
data class PlayerForm(
    val teamId: Long,
    val playerId: Long,
    val leagueId: Long,
    val position: String,
    val formScore: Double?,
    val avgRating: Double?,
    val adjustedRating: Double?,
    val qualifyingGames: Int,
    val eligible: Boolean,
    val matches: List<FormAppearance>,
) {
    val games: Int get() = matches.size
    val minutes: Int get() = matches.sumOf { it.minutes }
}

/**
 * 계산 조정값입니다. 실제 값은 yml(`footballay.player-form`)에서 옵니다.
 *
 * @property window 선수가 그 팀에서 실제로 뛴 최근 몇 경기를 볼지. 대회마다 이만큼씩 고릅니다.
 * @property lookbackDays 며칠 전 경기까지 볼지. 이보다 오래된 출전은 폼으로 보지 않습니다.
 * @property minMinutes 노출 기준: 이 시간 이상 뛰고 평점이 있는 경기만 센다
 * @property minGames 노출 기준: [minMinutes] 이상 뛴 경기가 이만큼 있어야 한다
 * @property provisionalHours 킥오프 후 이 시간이 지나지 않은 경기는 가채점이라 뺀다
 * @property significance F 검정 유의수준. 선수 간 평점 차이가 운만으로 나올 확률이 이보다 작은 대회만 점수를 냅니다.
 */
data class PlayerFormSettings(
    val window: Int = 5,
    val lookbackDays: Long = 90,
    val minMinutes: Int = 20,
    val minGames: Int = 2,
    val provisionalHours: Long = 24,
    val significance: Double = 0.05,
    val zClamp: Double = 2.5,
)

/**
 * 계산 결과 요약. 다시 계산(저장)과 미리보기 응답에 같이 씁니다.
 *
 * @property forms (팀, 선수, 대회) 폼 수. 한 선수가 두 대회에서 뛰면 둘로 셉니다.
 * @property priors 대회별 비교 기준
 * @property changes 실제로 바뀐 행 수. 저장하지 않은 미리보기면 null
 */
data class FormRefreshReport(
    val computedAt: Instant,
    val kickoffFrom: Instant,
    val loadedRows: Int,
    val unlinkedRows: Int,
    val duplicateRows: Int,
    val teamMatches: Int,
    val excludedTeamMatches: Map<String, Int>,
    val players: Int,
    val forms: Int,
    val eligibleForms: Int,
    val priors: List<PriorSummary>,
    val elapsedMs: Long,
    val changes: FormChanges? = null,
)

/** 저장하면서 넣거나 고친 행 수와 지운 행 수. 값이 그대로인 행은 세지 않습니다. */
data class FormChanges(
    val formsWritten: Int,
    val formsDeleted: Int,
    val matchesWritten: Int,
    val matchesDeleted: Int,
)

/**
 * @property scored 선수 간 차이가 운만으로 설명되지 않아 점수를 낸 대회인지. false 면 [k], [tau] 는 null
 * @property pValue 실력이 모두 같은데도 이만큼 벌어질 확률. 기록이 부족해 검정하지 못했으면 null
 */
data class PriorSummary(
    val leagueId: Long,
    val scored: Boolean,
    val pValue: Double?,
    val mean: Double,
    val k: Double?,
    val tau: Double?,
    val players: Int,
)
