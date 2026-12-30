package com.footballay.core.web.admin.playerform.dto

import com.footballay.core.domain.facade.PlayerFormPreview
import com.footballay.core.domain.facade.PreviewPlayer
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.PlayerRecentForm
import com.footballay.core.domain.playerform.TeamForms
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.RecentFixture
import com.footballay.core.domain.playerform.port.RecentMatch
import com.footballay.core.domain.playerform.port.SquadPlayer
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import java.time.Instant

/** @property form 최근 기간에 이 팀에서 뛴 기록이 없으면 null. 뛰었지만 표본이 부족하면 `eligible=false`, `formScore=null` 입니다. */
data class SquadPlayerResponse(
    val playerUid: String,
    val playerName: String,
    val form: FormSummary?,
) {
    companion object {
        fun from(player: SquadPlayer) = SquadPlayerResponse(player.playerUid, player.playerName, player.form)
    }
}

/** @property featuredPlayerUids 주목할 선수. [players] 안의 선수를 가리킵니다. */
data class TeamFormsResponse(
    val teamUid: String,
    val teamName: String,
    val featuredPlayerUids: List<String>,
    val players: List<SquadPlayerResponse>,
) {
    companion object {
        fun from(team: TeamForms) =
            TeamFormsResponse(
                teamUid = team.team.uid,
                teamName = team.team.name,
                featuredPlayerUids = team.featured.map { it.playerUid },
                players = team.players.map(SquadPlayerResponse::from),
            )
    }
}

data class FixtureFormsResponse(
    val fixtureUid: String,
    val kickoff: Instant?,
    val home: TeamFormsResponse?,
    val away: TeamFormsResponse?,
) {
    companion object {
        fun from(forms: FixtureForms) =
            FixtureFormsResponse(
                fixtureUid = forms.fixture.fixtureUid,
                kickoff = forms.fixture.kickoff,
                home = forms.home?.let(TeamFormsResponse::from),
                away = forms.away?.let(TeamFormsResponse::from),
            )
    }
}

/**
 * @property fixture 경기 정보. 경기가 삭제됐으면 null 이라 상세 링크를 만들 수 없습니다.
 * @property stats 원본 그대로의 값. 원본이 0 회를 null 로 주는 일이 많습니다.
 */
data class RecentMatchResponse(
    val fixture: RecentFixture?,
    val minutes: Int,
    val rating: Double?,
    val stats: MatchStats,
) {
    companion object {
        fun from(match: RecentMatch) = RecentMatchResponse(match.fixture, match.minutes, match.rating, match.stats)
    }
}

data class PlayerFormDetailResponse(
    val playerUid: String,
    val playerName: String,
    val teamUid: String,
    val teamName: String,
    val form: FormSummary,
    val summary: RecentStatsSummary,
    val matches: List<RecentMatchResponse>,
) {
    companion object {
        fun from(recent: PlayerRecentForm) =
            PlayerFormDetailResponse(
                playerUid = recent.detail.playerUid,
                playerName = recent.detail.playerName,
                teamUid = recent.detail.teamUid,
                teamName = recent.detail.teamName,
                form = recent.detail.form,
                summary = recent.summary,
                matches = recent.detail.matches.map(RecentMatchResponse::from),
            )
    }
}

/** 미리보기에서 바꿔 볼 기준값. 비우면 설정값을 씁니다. */
data class PlayerFormPreviewRequest(
    @field:Min(1) @field:Max(20)
    val window: Int? = null,
    @field:Min(1) @field:Max(365)
    val lookbackDays: Long? = null,
    @field:Min(0) @field:Max(120)
    val minMinutes: Int? = null,
    @field:Min(0) @field:Max(20)
    val minGames: Int? = null,
)

data class PlayerFormPreviewResponse(
    val report: FormRefreshReport,
    val players: List<PreviewPlayer>,
) {
    companion object {
        fun from(preview: PlayerFormPreview) = PlayerFormPreviewResponse(preview.report, preview.players)
    }
}
