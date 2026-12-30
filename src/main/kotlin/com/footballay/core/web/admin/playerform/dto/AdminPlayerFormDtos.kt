package com.footballay.core.web.admin.playerform.dto

import com.footballay.core.domain.facade.PlayerFormPreview
import com.footballay.core.domain.facade.PreviewPlayer
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.PlayerForms
import com.footballay.core.domain.playerform.PlayerTeamForm
import com.footballay.core.domain.playerform.SquadPlayerForm
import com.footballay.core.domain.playerform.TeamForms
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.RecentFixture
import com.footballay.core.domain.playerform.port.RecentMatch
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import java.time.Instant

/**
 * @property form 최근 기간에 이 팀에서 뛴 기록이 없으면 null. 뛰었지만 표본이 부족하면 `eligible=false`, `formScore=null` 입니다.
 * @property recentStats 최근 경기 합산 통계. [form] 이 null 이면 null
 * @property recentFixtureUids 계산에 쓴 경기. 최신순
 */
data class SquadPlayerResponse(
    val playerUid: String,
    val playerName: String,
    val form: FormSummary?,
    val recentStats: RecentStatsSummary?,
    val recentFixtureUids: List<String>,
) {
    companion object {
        fun from(player: SquadPlayerForm) =
            SquadPlayerResponse(
                playerUid = player.playerUid,
                playerName = player.playerName,
                form = player.form,
                recentStats = player.recentStats,
                recentFixtureUids = player.recentFixtureUids,
            )
    }
}

data class TeamFormsResponse(
    val teamUid: String,
    val teamName: String,
    val players: List<SquadPlayerResponse>,
) {
    companion object {
        fun from(team: TeamForms) =
            TeamFormsResponse(team.team.uid, team.team.name, team.players.map(SquadPlayerResponse::from))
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

data class PlayerTeamFormResponse(
    val teamUid: String,
    val teamName: String,
    val form: FormSummary,
    val recentStats: RecentStatsSummary,
    val matches: List<RecentMatchResponse>,
) {
    companion object {
        fun from(form: PlayerTeamForm) =
            PlayerTeamFormResponse(
                teamUid = form.detail.team.uid,
                teamName = form.detail.team.name,
                form = form.detail.form,
                recentStats = form.recentStats,
                matches = form.detail.matches.map(RecentMatchResponse::from),
            )
    }
}

/** @property forms 최근 기간에 뛴 팀별 폼. 가장 최근에 뛴 팀이 먼저이고, 뛴 기록이 없으면 비어 있습니다. */
data class PlayerFormsResponse(
    val playerUid: String,
    val playerName: String,
    val forms: List<PlayerTeamFormResponse>,
) {
    companion object {
        fun from(forms: PlayerForms) =
            PlayerFormsResponse(forms.player.uid, forms.player.name, forms.forms.map(PlayerTeamFormResponse::from))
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
