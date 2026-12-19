package com.footballay.core.web.admin.precheck

import com.fasterxml.jackson.databind.JsonNode
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import com.footballay.core.infra.precheck.persistence.entity.LeaguePrecheck
import com.footballay.core.infra.precheck.persistence.repository.PrecheckPollRow
import com.footballay.core.infra.precheck.quality.ReportHeadline
import java.time.Instant

data class PrecheckLeagueResponse(
    val id: Long,
    val name: String,
    val sportmonksLeagueId: Long,
    val sportmonksSeasonId: Long,
    val apisportsLeagueId: Long,
    val apisportsSeason: Int,
) {
    companion object {
        fun of(l: LeaguePrecheck) =
            PrecheckLeagueResponse(
                l.id!!,
                l.name,
                l.sportmonksLeagueId,
                l.sportmonksSeasonId,
                l.apisportsLeagueId,
                l.apisportsSeason,
            )
    }
}

data class PrecheckCandidateResponse(
    val id: Long,
    val provider: PrecheckProvider,
    val providerFixtureId: Long,
    val kickoffAt: Instant?,
    val homeTeamName: String?,
    val awayTeamName: String?,
    val fetchedAt: Instant,
) {
    companion object {
        fun of(f: FixturePrecheck) =
            PrecheckCandidateResponse(
                f.id!!,
                f.provider,
                f.providerFixtureId,
                f.kickoffAt,
                f.homeTeamName,
                f.awayTeamName,
                f.fetchedAt,
            )
    }
}

data class PrecheckCandidateListResponse(
    val leaguePrecheckId: Long,
    val lastFetchedAt: Instant?,
    val sportmonks: List<PrecheckCandidateResponse>,
    val apisports: List<PrecheckCandidateResponse>,
)

data class PrecheckRegisterRequest(
    val sportmonksFixturePrecheckId: Long,
    val apisportsFixturePrecheckId: Long,
)

data class PrecheckTargetResponse(
    val id: Long,
    val status: PrecheckTargetStatus,
    val sportmonks: PrecheckCandidateResponse,
    val apisports: PrecheckCandidateResponse,
    val smCallCount: Int,
    val asCallCount: Int,
    val state: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val triggers: List<String>?,
) {
    companion object {
        fun of(
            t: FixturePrecheckTarget,
            triggers: List<String>? = null,
        ) = PrecheckTargetResponse(
            t.id!!,
            t.status,
            PrecheckCandidateResponse.of(t.sportmonksFixture),
            PrecheckCandidateResponse.of(t.apisportsFixture),
            t.smCallCount,
            t.asCallCount,
            t.state,
            t.createdAt,
            t.updatedAt,
            triggers,
        )
    }
}

/** 목록용입니다. 진행 상태(state)와 trigger는 상세 조회에만 둡니다. */
data class PrecheckTargetListItem(
    val id: Long,
    val status: PrecheckTargetStatus,
    val sportmonks: PrecheckCandidateResponse,
    val apisports: PrecheckCandidateResponse,
    val smCallCount: Int,
    val asCallCount: Int,
    val createdAt: Instant,
    val updatedAt: Instant,
    val reportComputedAt: Instant?,
    val headline: ReportHeadline?,
) {
    companion object {
        fun of(
            t: FixturePrecheckTarget,
            headline: ReportHeadline?,
        ) = PrecheckTargetListItem(
            t.id!!,
            t.status,
            PrecheckCandidateResponse.of(t.sportmonksFixture),
            PrecheckCandidateResponse.of(t.apisportsFixture),
            t.smCallCount,
            t.asCallCount,
            t.createdAt,
            t.updatedAt,
            t.reportComputedAt,
            headline,
        )
    }
}

data class PrecheckPollResponse(
    val id: Long,
    val provider: PrecheckProvider,
    val phase: PrecheckPhase,
    val requestedAt: Instant,
    val durationMs: Int?,
    val httpStatus: Int?,
    val errorCode: String?,
    val rateLimitRemaining: Int?,
    val changed: Boolean,
    val summary: String?,
) {
    companion object {
        fun of(p: PrecheckPollRow) =
            PrecheckPollResponse(
                p.id,
                p.provider,
                p.phase,
                p.requestedAt,
                p.durationMs,
                p.httpStatus,
                p.errorCode,
                p.rateLimitRemaining,
                p.changed,
                p.summary,
            )
    }
}

data class PrecheckReportResponse(
    val computedAt: Instant?,
    val report: JsonNode,
)
