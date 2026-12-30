package com.footballay.core.domain.playerform.model

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class RecentStatsSummaryTest {
    @Test
    @DisplayName("통계가 온 경기의 null 은 0 회로 보고, 90분당은 그 경기들의 출전 시간 전체로 나눈다")
    fun nullInProvidedMatchCountsAsZero() {
        val summary =
            RecentStatsSummary.of(
                listOf(90 to MatchStats(goals = 1, shots = 3), 90 to MatchStats(goals = null, shots = 1)),
            )

        assertThat(summary.goals).isEqualTo(CountStat(1, 0.5))
        assertThat(summary.shots).isEqualTo(CountStat(4, 2.0))
        assertThat(summary.fouls).isEqualTo(CountStat(0, 0.0))
    }

    @Test
    @DisplayName("통계가 통째로 null 인 경기는 합계와 출전 시간에서 모두 빠지고 statGames 로 드러난다")
    fun matchWithoutAnyStatsIsNotCounted() {
        val summary = RecentStatsSummary.of(listOf(90 to MatchStats(goals = 1), 90 to MatchStats.NONE))

        assertThat(summary.games).isEqualTo(2)
        assertThat(summary.statGames).isEqualTo(1)
        assertThat(summary.goals).isEqualTo(CountStat(1, 1.0))
    }

    @Test
    @DisplayName("통계가 온 경기가 없으면 0 이 아니라 null 이다")
    fun allMissingIsNull() {
        val summary = RecentStatsSummary.of(listOf(90 to MatchStats.NONE))

        assertThat(summary.goals).isNull()
        assertThat(summary.passAccuracy).isNull()
    }

    @Test
    @DisplayName("비율은 경기별 비율의 평균이 아니라 합끼리 나누고, 시도가 없으면 null 이다")
    fun ratioDividesSums() {
        val summary =
            RecentStatsSummary.of(
                listOf(
                    90 to MatchStats(passesCompleted = 9, passesAttempted = 10),
                    20 to MatchStats(passesCompleted = 1, passesAttempted = 2),
                ),
            )

        assertThat(summary.passAccuracy).isEqualTo(RatioStat(10, 12, 0.833))
        assertThat(summary.duelWinRate).isEqualTo(RatioStat(0, 0, null))
    }
}
