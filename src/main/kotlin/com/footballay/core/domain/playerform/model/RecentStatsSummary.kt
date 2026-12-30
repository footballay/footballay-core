package com.footballay.core.domain.playerform.model

import kotlin.math.pow
import kotlin.math.roundToLong

/** 횟수 지표의 최근 경기 합계와 90분당 값 */
data class CountStat(
    val total: Int,
    val per90: Double?,
)

/** 비율 지표. 경기별 비율의 평균이 아니라 성공 합 / 시도 합입니다. 시도가 없으면 [ratio] 는 null */
data class RatioStat(
    val succeeded: Int,
    val attempted: Int,
    val ratio: Double?,
)

/**
 * 최근 경기 통계의 합입니다. 저장하지 않고 경기별 통계에서 그때그때 냅니다.
 *
 * 통계가 온 경기([MatchStats.provided])만 셉니다. 분자, 분모, 90분당의 출전 시간 모두 같은 경기 집합을 씁니다.
 * 통계가 온 경기가 하나도 없으면 모든 지표가 null 입니다.
 *
 * @property games 최근 경기 수
 * @property statGames 그중 통계가 온 경기 수. [games] 보다 작으면 합계는 일부 경기만의 합입니다.
 */
data class RecentStatsSummary(
    val games: Int,
    val statGames: Int,
    val goals: CountStat?,
    val assists: CountStat?,
    val shots: CountStat?,
    val shotsOnTarget: CountStat?,
    val keyPasses: CountStat?,
    val tackles: CountStat?,
    val interceptions: CountStat?,
    val dribbles: CountStat?,
    val saves: CountStat?,
    val fouls: CountStat?,
    val passAccuracy: RatioStat?,
    val duelWinRate: RatioStat?,
) {
    companion object {
        /** @param matches 경기별 출전 시간과 통계 */
        fun of(matches: List<Pair<Int, MatchStats>>): RecentStatsSummary {
            val provided = matches.filter { (_, stats) -> stats.provided }
            val minutes = provided.sumOf { (minutes, _) -> minutes }

            fun sum(value: (MatchStats) -> Int?): Int = provided.sumOf { (_, stats) -> value(stats) ?: 0 }

            fun count(value: (MatchStats) -> Int?): CountStat? {
                if (provided.isEmpty()) return null
                val total = sum(value)
                return CountStat(total, if (minutes > 0) (total * 90.0 / minutes).rounded(2) else null)
            }

            fun ratio(
                succeeded: (MatchStats) -> Int?,
                attempted: (MatchStats) -> Int?,
            ): RatioStat? {
                if (provided.isEmpty()) return null
                val success = sum(succeeded)
                val tries = sum(attempted)
                return RatioStat(success, tries, if (tries > 0) (success.toDouble() / tries).rounded(3) else null)
            }

            return RecentStatsSummary(
                games = matches.size,
                statGames = provided.size,
                goals = count { it.goals },
                assists = count { it.assists },
                shots = count { it.shots },
                shotsOnTarget = count { it.shotsOnTarget },
                keyPasses = count { it.keyPasses },
                tackles = count { it.tackles },
                interceptions = count { it.interceptions },
                dribbles = count { it.dribbles },
                saves = count { it.saves },
                fouls = count { it.fouls },
                passAccuracy = ratio({ it.passesCompleted }, { it.passesAttempted }),
                duelWinRate = ratio({ it.duelsWon }, { it.duelsTotal }),
            )
        }
    }
}

internal fun Double.rounded(digits: Int): Double {
    val scale = 10.0.pow(digits)
    return (this * scale).roundToLong() / scale
}
