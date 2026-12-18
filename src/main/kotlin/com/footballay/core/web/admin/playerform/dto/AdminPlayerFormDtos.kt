package com.footballay.core.web.admin.playerform.dto

import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.HighlightedForm
import com.footballay.core.domain.playerform.TeamForms
import com.footballay.core.domain.playerform.highlight.Highlight
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MetricStat
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import java.time.Instant

data class PlayerFormResponse(
    val scopeKey: String,
    val playerUid: String,
    val playerName: String,
    val teamUid: String,
    val teamName: String,
    val position: String,
    val formScore: Double,
    val avgRating: Double?,
    val games: Int,
    val minutes: Int,
    val eligible: Boolean,
    val stats: Map<String, MetricStat>,
    val highlights: List<HighlightResponse>,
    val computedAt: Instant,
) {
    companion object {
        fun from(highlighted: HighlightedForm) =
            highlighted.form.let {
                PlayerFormResponse(
                    scopeKey = it.scopeKey,
                    playerUid = it.playerUid,
                    playerName = it.playerName,
                    teamUid = it.teamUid,
                    teamName = it.teamName,
                    position = it.position,
                    formScore = it.formScore,
                    avgRating = it.avgRating,
                    games = it.games,
                    minutes = it.minutes,
                    eligible = it.eligible,
                    stats = it.stats,
                    highlights = highlighted.highlights.map(HighlightResponse::from),
                    computedAt = it.computedAt,
                )
            }
    }
}

data class HighlightResponse(
    val metric: String,
    val pct: Double,
    val total: Int,
    val per90: Double?,
    val ratio: Double?,
) {
    companion object {
        fun from(highlight: Highlight) =
            HighlightResponse(
                metric = highlight.metric,
                pct = highlight.pct,
                total = highlight.stat.total,
                per90 = highlight.stat.per90,
                ratio = highlight.stat.ratio,
            )
    }
}

data class TeamFormsResponse(
    val teamUid: String,
    val teamName: String,
    val players: List<PlayerFormResponse>,
) {
    companion object {
        fun from(team: TeamForms) =
            TeamFormsResponse(team.team.uid, team.team.name, team.players.map(PlayerFormResponse::from))
    }
}

data class FixtureFormsResponse(
    val fixtureUid: String,
    val kickoff: Instant?,
    val leagueUid: String,
    val scopeKey: String,
    val home: TeamFormsResponse?,
    val away: TeamFormsResponse?,
) {
    companion object {
        fun from(forms: FixtureForms) =
            FixtureFormsResponse(
                fixtureUid = forms.fixture.fixtureUid,
                kickoff = forms.fixture.kickoff,
                leagueUid = forms.fixture.leagueUid,
                scopeKey = forms.scopeKey,
                home = forms.home?.let(TeamFormsResponse::from),
                away = forms.away?.let(TeamFormsResponse::from),
            )
    }
}

/** 미리보기에서 바꿔 볼 기준값. 비우면 설정값을 씁니다. */
data class PlayerFormPreviewRequest(
    @field:Min(1) @field:Max(20)
    val window: Int? = null,
    @field:Min(0) @field:Max(120)
    val minMinutes: Int? = null,
    @field:Min(0) @field:Max(20)
    val minGames: Int? = null,
    @field:Min(0) @field:Max(365)
    val staleTeamDays: Long? = null,
)

data class PlayerFormPreviewResponse(
    val report: FormRefreshReport,
    val players: List<PreviewPlayerResponse>,
)

/** 저장 전 계산 결과 한 줄. 이름은 core 테이블에서 붙입니다. 이름을 못 찾으면 null 입니다. */
data class PreviewPlayerResponse(
    val playerUid: String?,
    val playerName: String?,
    val teamUid: String?,
    val teamName: String?,
    val position: String,
    val formScore: Double,
    val avgRating: Double?,
    val games: Int,
    val minutes: Int,
    val eligible: Boolean,
    val stats: Map<String, MetricStat>,
)
