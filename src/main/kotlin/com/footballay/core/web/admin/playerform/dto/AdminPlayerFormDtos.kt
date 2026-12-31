package com.footballay.core.web.admin.playerform.dto

import com.footballay.core.domain.facade.PlayerFormPreview
import com.footballay.core.domain.facade.PreviewPlayer
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.LeagueForm
import com.footballay.core.domain.playerform.OverallRecord
import com.footballay.core.domain.playerform.PlayerForms
import com.footballay.core.domain.playerform.PlayerTeamForms
import com.footballay.core.domain.playerform.SquadPlayerForms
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
 * 대회를 가리지 않은 최근 경기 기록. 폼 점수는 대회별로만 있습니다.
 *
 * @property recentFixtureUids 최신순. 그 뒤 삭제된 경기는 빠집니다.
 */
data class OverallRecordResponse(
    val games: Int,
    val minutes: Int,
    val avgRating: Double?,
    val recentStats: RecentStatsSummary,
    val recentFixtureUids: List<String>,
) {
    companion object {
        fun from(record: OverallRecord) =
            OverallRecordResponse(
                games = record.games,
                minutes = record.minutes,
                avgRating = record.avgRating,
                recentStats = record.recentStats,
                recentFixtureUids = record.matches.fixtureUids(),
            )
    }
}

/**
 * @property form 선수의 출전이 부족하거나, 경기가 적어 선수 간 차이를 운과 구분할 수 없는 대회면
 *   `eligible=false`, `formScore=null` 입니다.
 * @property recentFixtureUids 계산에 쓴 그 대회 경기. 최신순이며, 그 뒤 삭제된 경기는 빠집니다.
 */
data class LeagueFormResponse(
    val leagueUid: String,
    val leagueName: String,
    val form: FormSummary,
    val recentStats: RecentStatsSummary,
    val recentFixtureUids: List<String>,
) {
    companion object {
        fun from(form: LeagueForm) =
            LeagueFormResponse(
                leagueUid = form.league.uid,
                leagueName = form.league.name,
                form = form.form,
                recentStats = form.recentStats,
                recentFixtureUids = form.matches.fixtureUids(),
            )
    }
}

private fun List<RecentMatch>.fixtureUids() = mapNotNull { it.fixture?.fixtureUid }

/**
 * @property overall 최근 기간에 이 팀에서 뛴 기록이 없으면 null
 * @property forms 대회별 폼. 가장 최근에 뛴 대회가 먼저이고, 뛴 기록이 없으면 비어 있습니다.
 */
data class SquadPlayerResponse(
    val playerUid: String,
    val playerName: String,
    val overall: OverallRecordResponse?,
    val forms: List<LeagueFormResponse>,
) {
    companion object {
        fun from(player: SquadPlayerForms) =
            SquadPlayerResponse(
                playerUid = player.playerUid,
                playerName = player.playerName,
                overall = player.overall?.let(OverallRecordResponse::from),
                forms = player.forms.map(LeagueFormResponse::from),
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

/** @property matches 계산에 쓴 그 대회 경기. 최신순 */
data class LeagueFormDetailResponse(
    val leagueUid: String,
    val leagueName: String,
    val form: FormSummary,
    val recentStats: RecentStatsSummary,
    val matches: List<RecentMatchResponse>,
) {
    companion object {
        fun from(form: LeagueForm) =
            LeagueFormDetailResponse(
                leagueUid = form.league.uid,
                leagueName = form.league.name,
                form = form.form,
                recentStats = form.recentStats,
                matches = form.matches.map(RecentMatchResponse::from),
            )
    }
}

/** @property forms 대회별 폼. 가장 최근에 뛴 대회가 먼저 옵니다. */
data class PlayerTeamFormsResponse(
    val teamUid: String,
    val teamName: String,
    val overall: OverallRecordResponse,
    val forms: List<LeagueFormDetailResponse>,
) {
    companion object {
        fun from(team: PlayerTeamForms) =
            PlayerTeamFormsResponse(
                teamUid = team.team.uid,
                teamName = team.team.name,
                overall = OverallRecordResponse.from(team.overall),
                forms = team.forms.map(LeagueFormDetailResponse::from),
            )
    }
}

/** @property teams 최근 기간에 뛴 팀별 폼. 가장 최근에 뛴 팀이 먼저이고, 뛴 기록이 없으면 비어 있습니다. */
data class PlayerFormsResponse(
    val playerUid: String,
    val playerName: String,
    val teams: List<PlayerTeamFormsResponse>,
) {
    companion object {
        fun from(forms: PlayerForms) =
            PlayerFormsResponse(forms.player.uid, forms.player.name, forms.teams.map(PlayerTeamFormsResponse::from))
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
