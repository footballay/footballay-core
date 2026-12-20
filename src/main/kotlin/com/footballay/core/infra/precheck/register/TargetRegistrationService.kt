package com.footballay.core.infra.precheck.register

import com.footballay.core.infra.precheck.config.PrecheckProperties
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import com.footballay.core.logger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 관리자가 고른 Sportmonks 경기 1개 + ApiSports 경기 1개를 관측 대상으로 등록합니다.
 * 자동 짝짓기는 하지 않습니다. 킥오프 차이는 경고만 하고 등록은 막지 않습니다.
 */
@Service
class TargetRegistrationService(
    private val properties: PrecheckProperties,
    private val fixtureRepository: FixturePrecheckRepository,
    private val targetRepository: FixturePrecheckTargetRepository,
    private val jobRegistrar: PrecheckJobRegistrar,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    @Transactional
    fun register(
        sportmonksFixturePrecheckId: Long,
        apisportsFixturePrecheckId: Long,
    ): RegistrationResult {
        require(properties.enabled) { "precheck가 꺼져 있습니다(footballay.precheck.enabled=false)." }
        val sm = findFixture(sportmonksFixturePrecheckId, PrecheckProvider.SPORTMONKS)
        val apiSports = findFixture(apisportsFixturePrecheckId, PrecheckProvider.API_SPORTS)
        val smKickoff = requireNotNull(sm.kickoffAt) { "Sportmonks 후보 ${sm.id} 의 킥오프가 없습니다." }
        val asKickoff = requireNotNull(apiSports.kickoffAt) { "ApiSports 후보 ${apiSports.id} 의 킥오프가 없습니다." }
        val kickoffAt = minOf(smKickoff, asKickoff)

        val active = targetRepository.findWithFixturesByStatusIn(ACTIVE)
        active
            .firstOrNull { it.sportmonksFixture.id == sm.id || it.apisportsFixture.id == apiSports.id }
            ?.let { throw IllegalStateException("이미 활성 target ${it.id} 이 같은 경기를 관측 중입니다.") }
        active
            .filter { it.status != PrecheckTargetStatus.POST }
            .firstOrNull { other ->
                val otherKickoff = other.sportmonksFixture.kickoffAt ?: return@firstOrNull false
                Duration.between(otherKickoff, kickoffAt).abs() < LIVE_WINDOW
            }?.let {
                // Sportmonks 180회/h 한도에서 LIVE 30초 polling은 동시에 1경기만 감당합니다.
                throw IllegalStateException("LIVE 구간이 겹치는 활성 target ${it.id} 이 있습니다.")
            }

        val warnings = mutableListOf<String>()
        val kickoffGap = Duration.between(smKickoff, asKickoff).abs()
        if (kickoffGap > KICKOFF_GAP_WARNING) {
            warnings += "킥오프 차이 ${kickoffGap.toMinutes()}분 (SM $smKickoff / AS $asKickoff)"
        }

        val now = Instant.now(clock)
        val target =
            targetRepository.save(
                FixturePrecheckTarget(
                    apisportsFixture = apiSports,
                    sportmonksFixture = sm,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        jobRegistrar.scheduleInitial(target.id!!, kickoffAt, now)
        log.info(
            "Precheck target registered. targetId={}, sm={}, as={}, kickoffAt={}, warnings={}",
            target.id,
            sm.providerFixtureId,
            apiSports.providerFixtureId,
            kickoffAt,
            warnings,
        )
        return RegistrationResult(target.id!!, kickoffAt, warnings)
    }

    /**
     * 등록 뒤 provider가 킥오프를 옮겼으면, 아직 경기 전(SCHEDULED·PRE)인 target의 trigger를 새 킥오프로 다시 겁니다.
     * [kickoffBefore]는 후보 킥오프를 고치기 전에 읽은 target 킥오프입니다. 다시 걸었으면 true입니다.
     */
    fun rescheduleIfKickoffMoved(
        target: FixturePrecheckTarget,
        kickoffBefore: Instant?,
        now: Instant,
    ): Boolean {
        val kickoffAfter = kickoffOf(target) ?: return false
        if (target.status !in BEFORE_KICKOFF || kickoffAfter == kickoffBefore) return false
        jobRegistrar.reschedule(target.id!!, kickoffAfter, now)
        log.info(
            "Precheck target rescheduled by kickoff change. targetId={}, before={}, after={}, sm={}, as={}",
            target.id,
            kickoffBefore,
            kickoffAfter,
            target.sportmonksFixture.kickoffAt,
            target.apisportsFixture.kickoffAt,
        )
        return true
    }

    /** 결과(poll 행)는 남기고 job만 지웁니다. */
    @Transactional
    fun cancel(targetId: Long): FixturePrecheckTarget {
        val target =
            targetRepository.findById(targetId).orElseThrow {
                NoSuchElementException("target $targetId 가 없습니다.")
            }
        check(target.status in ACTIVE) { "이미 끝난 target입니다. status=${target.status}" }
        target.status = PrecheckTargetStatus.CANCELLED
        target.updatedAt = Instant.now(clock)
        jobRegistrar.delete(targetId)
        return target
    }

    private fun findFixture(
        id: Long,
        provider: PrecheckProvider,
    ): FixturePrecheck {
        val fixture = fixtureRepository.findById(id).orElseThrow { NoSuchElementException("후보 $id 가 없습니다.") }
        require(fixture.provider == provider) { "후보 $id 는 $provider 가 아니라 ${fixture.provider} 입니다." }
        return fixture
    }

    companion object {
        /** 등록 때와 같이 두 provider 킥오프 중 이른 시각입니다. */
        fun kickoffOf(target: FixturePrecheckTarget): Instant? =
            listOfNotNull(target.sportmonksFixture.kickoffAt, target.apisportsFixture.kickoffAt).minOrNull()

        /** 킥오프가 바뀌면 trigger를 다시 거는 상태입니다. LIVE부터는 이미 경기를 따라가는 중이라 건드리지 않습니다. */
        val BEFORE_KICKOFF = setOf(PrecheckTargetStatus.SCHEDULED, PrecheckTargetStatus.PRE)

        val ACTIVE =
            setOf(
                PrecheckTargetStatus.SCHEDULED,
                PrecheckTargetStatus.PRE,
                PrecheckTargetStatus.LIVE,
                PrecheckTargetStatus.POST,
            )
        val KICKOFF_GAP_WARNING: Duration = Duration.ofMinutes(15)
        val LIVE_WINDOW: Duration = Duration.ofMinutes(150)
    }
}

data class RegistrationResult(
    val targetId: Long,
    val kickoffAt: Instant,
    val warnings: List<String>,
)
