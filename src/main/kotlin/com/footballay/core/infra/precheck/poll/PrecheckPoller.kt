package com.footballay.core.infra.precheck.poll

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.config.PrecheckProperties
import com.footballay.core.infra.precheck.evaluate.PrecheckReportService
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckPoll
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import com.footballay.core.infra.precheck.source.ObservationSource
import com.footballay.core.infra.precheck.source.SourceResult
import com.footballay.core.infra.precheck.source.apisports.ApiSportsObservationSource
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksObservationSource
import com.footballay.core.logger
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * poll 1회: 두 provider를 부르고, 원문은 S3에, 호출 기록·요약은 poll 행에 남기고, 구간을 넘깁니다.
 * 판정은 종료 관측 시점과 POST 체크포인트마다 S3 원문 전체로 다시 계산해 target에 저장합니다.
 */
@Component
class PrecheckPoller(
    private val properties: PrecheckProperties,
    private val targetRepository: FixturePrecheckTargetRepository,
    private val pollRepository: FixturePrecheckPollRepository,
    private val fixtureRepository: FixturePrecheckRepository,
    private val registrationService: TargetRegistrationService,
    private val sportmonksSource: SportmonksObservationSource,
    private val apiSportsSource: ApiSportsObservationSource,
    private val jobRegistrar: PrecheckJobRegistrar,
    private val rawStore: PrecheckRawStore,
    private val reportService: PrecheckReportService,
    private val objectMapper: ObjectMapper,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    fun poll(
        targetId: Long,
        phase: PrecheckPhase,
        lastCheckpoint: Boolean = false,
    ) {
        val target = targetRepository.findWithFixturesById(targetId)
        if (target == null || target.status in TERMINAL) {
            log.info("Precheck target inactive, deleting job. targetId={}, status={}", targetId, target?.status)
            jobRegistrar.delete(targetId)
            return
        }
        if (!properties.enabled) {
            log.warn("Precheck disabled, skipping poll. targetId={}", targetId)
            return
        }
        if (phase.ordinal < currentPhase(target.status).ordinal) {
            // 구간이 이미 넘어갔는데 남은 trigger가 한 번 더 울린 경우.
            log.info("Stale precheck trigger ignored. targetId={}, phase={}, status={}", targetId, phase, target.status)
            return
        }

        val now = Instant.now(clock)
        val smCalls = pollRepository.countCalls(targetId, PrecheckProvider.SPORTMONKS)
        val asCalls = pollRepository.countCalls(targetId, PrecheckProvider.API_SPORTS)
        if (smCalls >= MAX_CALLS_PER_TARGET || asCalls >= MAX_CALLS_PER_TARGET) {
            finish(target, PrecheckTargetStatus.BUDGET_EXHAUSTED, now)
            return
        }

        val sm = observeSportmonks(target, phase, now)
        val apiSports = observe(target, apiSportsSource, target.apisportsFixture.providerFixtureId, phase)

        val previousStatus = target.status
        target.status = statusFor(phase)
        if (sm != null) target.smCallCount += 1
        target.asCallCount += 1
        target.updatedAt = now

        val state = readState(target)
        val nextState =
            state.copy(
                smFinishedAt = state.smFinishedAt ?: sm?.observation?.takeIf { it.status in ENDED }?.observedAt,
                asFinishedAt = state.asFinishedAt ?: apiSports.observation?.takeIf { it.status in ENDED }?.observedAt,
            )

        // 연기·취소는 경기 전(PRE)에도 끝냅니다. 한쪽만 알리면 오보일 수 있어 양쪽이 같이 알릴 때만 끝냅니다.
        if (phase != PrecheckPhase.POST && bothNotPlayed(sm?.observation, apiSports.observation)) {
            writeState(target, nextState)
            finish(target, PrecheckTargetStatus.NOT_PLAYED, now)
            return
        }

        when (phase) {
            PrecheckPhase.PRE -> followKickoffChange(target, sm?.observation, apiSports.observation, now)
            PrecheckPhase.LIVE -> {
                if (previousStatus != PrecheckTargetStatus.LIVE) jobRegistrar.unschedulePre(targetId)
                val kickoffAt = TargetRegistrationService.kickoffOf(target)
                val reason =
                    when {
                        nextState.smFinishedAt != null && nextState.asFinishedAt != null -> "BOTH_FINISHED"
                        kickoffAt != null &&
                            now >=
                            kickoffAt.plus(
                                PrecheckJobRegistrar.LIVE_SAFETY_LIMIT,
                            )
                        -> "SAFETY_LIMIT"
                        else -> null
                    }
                if (reason != null) {
                    writeState(target, nextState.copy(liveEndedAt = now, liveEndReason = reason))
                    target.status = PrecheckTargetStatus.POST
                    targetRepository.save(target)
                    jobRegistrar.switchToPost(targetId, now)
                    refreshReport(targetId)
                    return
                }
            }
            PrecheckPhase.POST ->
                if (lastCheckpoint) {
                    writeState(target, nextState)
                    finish(target, PrecheckTargetStatus.DONE, now)
                    refreshReport(targetId)
                    return
                }
        }
        writeState(target, nextState)
        targetRepository.save(target)
        if (phase == PrecheckPhase.POST) refreshReport(targetId)
    }

    /** PRE 응답의 킥오프가 저장된 후보 킥오프와 다르면 후보를 고치고, target 킥오프가 바뀌었으면 trigger를 다시 겁니다. */
    private fun followKickoffChange(
        target: FixturePrecheckTarget,
        sm: FixtureObservation?,
        apiSports: FixtureObservation?,
        now: Instant,
    ) {
        val kickoffBefore = TargetRegistrationService.kickoffOf(target)
        listOf(target.sportmonksFixture to sm, target.apisportsFixture to apiSports).forEach { (fixture, observation) ->
            val observed = observation?.scheduledKickoffAt ?: return@forEach
            if (observed != fixture.kickoffAt) {
                fixture.kickoffAt = observed
                fixtureRepository.save(fixture)
            }
        }
        registrationService.rescheduleIfKickoffMoved(target, kickoffBefore, now)
    }

    /** 종료 관측과 POST 체크포인트마다 판정을 다시 계산해 저장합니다. 실패해도 poll 흐름은 멈추지 않습니다. */
    private fun refreshReport(targetId: Long) {
        runCatching { reportService.computeAndSave(targetId) }
            .onFailure { log.error("Precheck report computation failed. targetId={}", targetId, it) }
    }

    /** rate limit 여유가 없으면 호출하지 않고 건너뜀 행만 남깁니다. 반환값 null = 건너뜀. */
    private fun observeSportmonks(
        target: FixturePrecheckTarget,
        phase: PrecheckPhase,
        now: Instant,
    ): SourceResult? {
        val last = pollRepository.findLastCalled(target.id!!, PrecheckProvider.SPORTMONKS)
        val remaining = last?.rateLimitRemaining
        if (remaining != null &&
            remaining < MIN_SM_RATE_LIMIT_REMAINING &&
            Duration.between(last.requestedAt, now) < SM_RATE_LIMIT_BACKOFF
        ) {
            pollRepository.save(
                FixturePrecheckPoll(
                    target = target,
                    provider = PrecheckProvider.SPORTMONKS,
                    phase = phase,
                    requestedAt = now,
                    errorCode = "SKIPPED_RATE_LIMIT",
                    rateLimitRemaining = remaining,
                ),
            )
            log.warn("Sportmonks call skipped by rate limit guard. targetId={}, remaining={}", target.id, remaining)
            return null
        }
        return observe(target, sportmonksSource, target.sportmonksFixture.providerFixtureId, phase)
    }

    private fun observe(
        target: FixturePrecheckTarget,
        source: ObservationSource,
        providerFixtureId: Long,
        phase: PrecheckPhase,
    ): SourceResult {
        val result = source.observe(providerFixtureId, phase)
        val raw = result.rawJson
        val hash = raw?.let { RawContent.hash(objectMapper, it) }
        val previousHash = pollRepository.findLastCalled(target.id!!, source.provider)?.contentHash
        val rawKey =
            if (raw != null && hash != null) {
                val key = rawObjectKey(target.id!!, source.provider, phase, result.call.requestedAt, hash)
                runCatching { rawStore.put(key, RawContent.gzip(raw)) }
                    .onFailure { log.warn("Precheck raw upload failed. targetId={}, key={}", target.id, key, it) }
                    .map { key }
                    .getOrNull()
            } else {
                null
            }
        pollRepository.save(
            FixturePrecheckPoll(
                target = target,
                provider = source.provider,
                phase = phase,
                requestedAt = result.call.requestedAt,
                durationMs = result.call.durationMs.toInt(),
                httpStatus = result.call.httpStatus,
                errorCode = result.call.errorCode,
                rateLimitRemaining = result.call.rateLimitRemaining,
                contentHash = hash,
                changed = hash != null && hash != previousHash,
                summary = result.observation?.let { objectMapper.writeValueAsString(summarize(it)) },
                rawObjectKey = rawKey,
            ),
        )
        return result
    }

    private fun rawObjectKey(
        targetId: Long,
        provider: PrecheckProvider,
        phase: PrecheckPhase,
        requestedAt: Instant,
        hash: String,
    ): String =
        "$RAW_PREFIX/${provider.name.lowercase()}/$targetId/${RAW_TIME.format(
            requestedAt,
        )}_${phase}_${hash.take(12)}.json.gz"

    private fun finish(
        target: FixturePrecheckTarget,
        status: PrecheckTargetStatus,
        now: Instant,
    ) {
        target.status = status
        target.updatedAt = now
        targetRepository.save(target)
        jobRegistrar.delete(target.id!!)
        log.info("Precheck target finished. targetId={}, status={}", target.id, status)
    }

    private fun readState(target: FixturePrecheckTarget): PrecheckTargetState =
        target.state?.let { runCatching { objectMapper.readValue(it, PrecheckTargetState::class.java) }.getOrNull() }
            ?: PrecheckTargetState()

    private fun writeState(
        target: FixturePrecheckTarget,
        state: PrecheckTargetState,
    ) {
        target.state = objectMapper.writeValueAsString(state)
    }

    private fun bothNotPlayed(
        sm: FixtureObservation?,
        apiSports: FixtureObservation?,
    ): Boolean = sm?.status in NOT_PLAYED && apiSports?.status in NOT_PLAYED

    private fun statusFor(phase: PrecheckPhase) =
        when (phase) {
            PrecheckPhase.PRE -> PrecheckTargetStatus.PRE
            PrecheckPhase.LIVE -> PrecheckTargetStatus.LIVE
            PrecheckPhase.POST -> PrecheckTargetStatus.POST
        }

    private fun currentPhase(status: PrecheckTargetStatus): PrecheckPhase =
        when (status) {
            PrecheckTargetStatus.LIVE -> PrecheckPhase.LIVE
            PrecheckTargetStatus.POST -> PrecheckPhase.POST
            else -> PrecheckPhase.PRE
        }

    companion object {
        const val MAX_CALLS_PER_TARGET = 400L
        const val RAW_PREFIX = "precheck/raw"
        private val RAW_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSS'Z'").withZone(ZoneOffset.UTC)
        const val MIN_SM_RATE_LIMIT_REMAINING = 20

        /** 남은 호출이 적으면 이 시간 동안 Sportmonks를 쉬었다가 한 번 다시 묻습니다. PRE 간격(5분)보다 길어야 합니다. */
        val SM_RATE_LIMIT_BACKOFF: Duration = Duration.ofMinutes(10)

        private val TERMINAL =
            setOf(
                PrecheckTargetStatus.DONE,
                PrecheckTargetStatus.NOT_PLAYED,
                PrecheckTargetStatus.CANCELLED,
                PrecheckTargetStatus.BUDGET_EXHAUSTED,
            )
        private val GOAL_KINDS = setOf(EventKind.GOAL, EventKind.OWN_GOAL, EventKind.PENALTY_GOAL)
        private val ENDED = setOf(NormalizedStatus.FINISHED)
        private val NOT_PLAYED =
            setOf(NormalizedStatus.POSTPONED, NormalizedStatus.CANCELLED, NormalizedStatus.ABANDONED)

        /** 목록 화면과 경기 중 확인용 요약입니다. 판정이 아니라 관측값 그대로입니다. */
        fun summarize(o: FixtureObservation): Map<String, Any?> =
            linkedMapOf(
                "status" to o.status.name,
                "rawStatus" to o.rawStatus,
                "minute" to o.minute,
                "score" to o.score?.let { "${it.home ?: "?"}-${it.away ?: "?"}" },
                "actualKickoffAt" to o.actualKickoffAt,
                "secondHalfStartAt" to o.secondHalfStartAt,
                "lineupConfirmed" to o.lineupConfirmed,
                "lineups" to o.lineups?.map { "${it.side}:${it.starters.size}+${it.bench.size}" },
                "events" to o.events?.size,
                "goals" to o.events?.count { it.kind in GOAL_KINDS },
                "subs" to o.events?.count { it.kind == EventKind.SUBSTITUTION },
                "teamStats" to o.teamStats?.mapValues { it.value.size },
                "playerStats" to o.playerStats?.size,
            )
    }
}
