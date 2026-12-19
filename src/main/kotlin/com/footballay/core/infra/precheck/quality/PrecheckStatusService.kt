package com.footballay.core.infra.precheck.quality

import com.footballay.core.infra.precheck.config.PrecheckProperties
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.persistence.repository.PrecheckPollRow
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

data class PrecheckStatus(
    val enabled: Boolean,
    val countsByStatus: Map<PrecheckTargetStatus, Long>,
    val active: List<ActiveTarget>,
    val sportmonksRateLimit: RateLimitObservation?,
)

data class ActiveTarget(
    val id: Long,
    val label: String,
    val status: PrecheckTargetStatus,
    val kickoffAt: Instant?,
    val lastPoll: Sides<LastPoll>,
    val nextFireAt: Instant?,
)

/** 실제로 호출한(건너뛰지 않은) 마지막 poll입니다. */
data class LastPoll(
    val at: Instant,
    val httpStatus: Int?,
    val errorCode: String?,
)

data class RateLimitObservation(
    val remaining: Int?,
    val observedAt: Instant,
    val targetId: Long,
)

/** "지금 제대로 돌고 있나"를 보는 용도입니다. 외부 호출은 없습니다. */
@Service
class PrecheckStatusService(
    private val properties: PrecheckProperties,
    private val targetRepository: FixturePrecheckTargetRepository,
    private val pollRepository: FixturePrecheckPollRepository,
    private val jobRegistrar: PrecheckJobRegistrar,
) {
    @Transactional(readOnly = true)
    fun status(): PrecheckStatus {
        val counts = targetRepository.countByStatus().associate { it.status to it.count }
        val active =
            targetRepository.findWithFixturesByStatusIn(ACTIVE_STATUSES).map { target ->
                val id = target.id!!
                ActiveTarget(
                    id = id,
                    label = PrecheckQualityService.label(target),
                    status = target.status,
                    kickoffAt = TargetRegistrationService.kickoffOf(target),
                    lastPoll =
                        Sides(
                            pollRepository.findLastCalled(id, PrecheckProvider.SPORTMONKS)?.let(::lastPoll),
                            pollRepository.findLastCalled(id, PrecheckProvider.API_SPORTS)?.let(::lastPoll),
                        ),
                    nextFireAt = jobRegistrar.nextFireAt(id),
                )
            }
        return PrecheckStatus(
            enabled = properties.enabled,
            countsByStatus = PrecheckTargetStatus.entries.associateWith { counts[it] ?: 0L },
            active = active,
            sportmonksRateLimit =
                pollRepository.findLatestRateLimit(PrecheckProvider.SPORTMONKS)?.let {
                    RateLimitObservation(it.remaining, it.requestedAt, it.targetId)
                },
        )
    }

    private fun lastPoll(row: PrecheckPollRow) = LastPoll(row.requestedAt, row.httpStatus, row.errorCode)

    companion object {
        /** job이 살아 있는 상태입니다. SCHEDULED도 다음 실행(PRE 시작)이 잡혀 있어 같이 보여줍니다. */
        private val ACTIVE_STATUSES =
            listOf(
                PrecheckTargetStatus.SCHEDULED,
                PrecheckTargetStatus.PRE,
                PrecheckTargetStatus.LIVE,
                PrecheckTargetStatus.POST,
            )
    }
}
