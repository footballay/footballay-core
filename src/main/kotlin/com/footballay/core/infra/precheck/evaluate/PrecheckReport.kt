package com.footballay.core.infra.precheck.evaluate

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.FixtureObservation
import java.time.Instant

/** poll 1회 = 1 entry. 건너뛴 호출이나 해석에 실패한 응답은 [observation]이 null입니다. */
data class TimelineEntry(
    val provider: PrecheckProvider,
    val phase: PrecheckPhase,
    val requestedAt: Instant,
    val durationMs: Int?,
    val httpStatus: Int?,
    val errorCode: String?,
    val rateLimitRemaining: Int?,
    val contentHash: String?,
    val observation: FixtureObservation?,
)

/**
 * 경기 1개의 판정 결과입니다. 시각은 모두 "그 provider에서 처음 관측한 poll 시각"이라
 * PRE는 5분, LIVE는 30초 해상도를 가집니다.
 */
data class PrecheckReport(
    val reference: ReferenceTimes,
    val providers: Map<PrecheckProvider, ProviderReport>,
    val comparison: Comparison,
)

/** 기준 시각. 실제 킥오프와 후반 시작은 Sportmonks periods에서 읽고, 없으면 예정 시각을 씁니다. */
data class ReferenceTimes(
    val scheduledKickoffAt: Instant?,
    val actualKickoffAt: Instant?,
    val secondHalfStartAt: Instant?,
    val actualKickoffSource: String,
)

data class ProviderReport(
    val lineup: LineupReport,
    val live: LiveReport,
    val post: PostReport,
    val issues: IssueReport,
    val api: ApiReport,
)

/** G1. lead는 (기준 킥오프 − 최초 관측), 분 단위입니다. 양수면 킥오프 전에 공개된 것입니다. */
data class LineupReport(
    val firstSeenAt: Instant?,
    val leadMinutes: Long?,
    val confirmedFirstSeenAt: Instant?,
    val confirmedLeadMinutes: Long?,
    val completenessAtFirst: LineupCompleteness?,
    val idNullAtFirst: Ratio?,
    val idNullAtKickoff: Ratio?,
    val idCompleteAt: Instant?,
    val starterChangesAfterOfficial: Int,
    val formationChangesAfterOfficial: Int,
)

data class LineupCompleteness(
    val starters: List<Int>,
    val bench: List<Int>,
    val formations: List<String?>,
    val missingPosition: Int,
    val missingJersey: Int,
)

data class Ratio(
    val count: Int,
    val total: Int,
)

/** G2. lag 단위는 초입니다. */
data class LiveReport(
    val firstInPlaySeenAt: Instant?,
    val liveStartLagSeconds: Long?,
    val halfTimeFirstSeenAt: Instant?,
    val secondHalfFirstSeenAt: Instant?,
    val finishedFirstSeenAt: Instant?,
    val statsStallMaxSeconds: Long?,
    val minuteLagMaxMinutes: Long?,
    val statFirstSeenAt: Map<String, Instant>,
    val playerStatsFirstSeenAt: Instant?,
    val statCoverageAtHalfTime: Ratio?,
    val statCoverageAtFinish: Ratio?,
)

/** G3. 종료 관측 이후 각 항목이 마지막으로 바뀐 시각(= 수렴 시각)과 종료 관측 기준 경과 분입니다. */
data class PostReport(
    val lastContentChangeAt: Instant?,
    val lastContentChangeAfterFinishMinutes: Long?,
    val passAccuracyFirstSeenAt: Instant?,
    val passAccuracyFirstSeenPhase: String?,
    val convergedAfterFinishMinutes: Map<String, Long>,
    val postFinishChanges: List<String>,
)

data class IssueReport(
    val statusRegressions: List<String>,
    val eventMutations: List<String>,
    val substitutionDirection: SubstitutionDirection?,
    val substitutionDirectionFlips: List<String>,
    val scoreEventMismatch: String?,
    val idNullAtFinal: Map<String, Ratio>,
    val playersMissingFromLineup: List<String>,
    val valueRangeViolations: List<String>,
    val cumulativeStatRegressions: CumulativeStatRegressions,
)

/**
 * 경기 중 줄어들면 안 되는 누적 지표가 줄어든 기록입니다.
 * 다른 provider에서도 같은 지표가 같은 폭으로 비슷한 시각에 줄었다면 공통 원천의 정정으로 보고 [sharedWithOtherProvider]에 둡니다.
 */
data class CumulativeStatRegressions(
    val sharedWithOtherProvider: List<String>,
    val onlyThisProvider: List<String>,
)

/**
 * 최종 관측의 교체 이벤트를 라인업으로 해석한 결과입니다.
 * playerIsIn: player가 벤치 → 들어온 선수(Sportmonks 규약), playerIsOut: player가 선발/교체 투입 선수 → 나간 선수.
 */
data class SubstitutionDirection(
    val total: Int,
    val playerIsIn: Int,
    val playerIsOut: Int,
    val unknown: Int,
)

/** C-API. gap은 연속 호출 간격 최대값(재배포 등으로 빠진 구간)입니다. */
data class ApiReport(
    val calls: Int,
    val skipped: Int,
    val errors: Map<String, Int>,
    val durationP50Ms: Int?,
    val durationP95Ms: Int?,
    val durationMaxMs: Int?,
    val minRateLimitRemaining: Int?,
    val maxLiveGapSeconds: Long?,
)

/** 두 provider 상대 비교. diff는 (ApiSports − Sportmonks) 초이고, 양수면 Sportmonks가 빨랐다는 뜻입니다. */
data class Comparison(
    val milestones: List<Milestone>,
    val scoreStates: List<Milestone>,
    val eventCountMilestones: List<Milestone>,
    val finalScore: Map<PrecheckProvider, String?>,
)

data class Milestone(
    val name: String,
    val sportmonksAt: Instant?,
    val apisportsAt: Instant?,
    val diffSeconds: Long?,
)
