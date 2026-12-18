package com.footballay.core.domain.playerform.rule

import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.TeamMatch
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * 계산에서 뺄 팀-경기를 고르는 규칙입니다. 팀-경기 단위로 통째로 빼고, [reason] 별로 몇 개 뺐는지 계산 요약에 남깁니다.
 *
 * 새 규칙은 이 인터페이스 구현 클래스를 Spring 빈으로 하나 추가하면 됩니다.
 */
interface AppearanceExclusionRule {
    val reason: String

    fun excludes(
        teamMatch: TeamMatch,
        now: Instant,
        settings: PlayerFormSettings,
    ): Boolean
}

/**
 * 경기 직후 ApiSports 선수 통계는 가채점이고 나중에 확정본으로 바뀝니다(가채점과 확정본 평점 상관 0.43).
 * 킥오프 후 [PlayerFormSettings.provisionalHours] 가 지나지 않은 경기는 뺍니다.
 */
@Component
class ProvisionalMatchRule : AppearanceExclusionRule {
    override val reason = "PROVISIONAL"

    override fun excludes(
        teamMatch: TeamMatch,
        now: Instant,
        settings: PlayerFormSettings,
    ): Boolean = teamMatch.kickoff.plus(Duration.ofHours(settings.provisionalHours)).isAfter(now)
}

/** 뛴 선수 전원의 평점이 없는 팀-경기. 수집이 덜 된 경기입니다. */
@Component
class MissingRatingsRule : AppearanceExclusionRule {
    override val reason = "NO_RATINGS"

    override fun excludes(
        teamMatch: TeamMatch,
        now: Instant,
        settings: PlayerFormSettings,
    ): Boolean = teamMatch.appearances.filter { it.played }.all { it.rating == null }
}

/** 팀 통계가 없거나 팀 패스 합이 0 인 팀-경기. 통계가 깨진 경기입니다. */
@Component
class BrokenTeamStatsRule : AppearanceExclusionRule {
    override val reason = "BROKEN_TEAM_STATS"

    override fun excludes(
        teamMatch: TeamMatch,
        now: Instant,
        settings: PlayerFormSettings,
    ): Boolean = !teamMatch.teamStatsPresent || (teamMatch.teamPasses ?: 0) == 0
}
