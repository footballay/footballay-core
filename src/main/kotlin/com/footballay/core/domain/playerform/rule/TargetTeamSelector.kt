package com.footballay.core.domain.playerform.rule

import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.TeamMatch
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * 계산 대상 팀을 고릅니다. 계산 로직과 떨어져 있어서 고르는 방식을 바꿔도 계산기는 건드리지 않습니다.
 */
interface TargetTeamSelector {
    fun select(
        teamMatches: List<TeamMatch>,
        now: Instant,
        settings: PlayerFormSettings,
    ): Set<Long>
}

/**
 * 마지막 경기가 [PlayerFormSettings.staleTeamDays] 보다 오래된 팀을 뺍니다. 리그에서 한참 전에 한 번 붙고
 * 사라진 팀(컵 대회 등)이 남지 않게 하려는 것입니다. 0 이하면 모든 팀을 고릅니다.
 */
@Component
class RecentlyActiveTeamSelector : TargetTeamSelector {
    override fun select(
        teamMatches: List<TeamMatch>,
        now: Instant,
        settings: PlayerFormSettings,
    ): Set<Long> {
        val lastKickoffByTeam =
            teamMatches.groupBy { it.teamId }.mapValues { (_, matches) ->
                matches.maxOf { it.kickoff }
            }
        if (settings.staleTeamDays <= 0) return lastKickoffByTeam.keys
        val threshold = now.minus(Duration.ofDays(settings.staleTeamDays))
        return lastKickoffByTeam.filterValues { !it.isBefore(threshold) }.keys
    }
}
