package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckPoll
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
interface FixturePrecheckPollRepository : JpaRepository<FixturePrecheckPoll, Long> {
    /** raw 컬럼을 읽지 않는 목록 조회용 projection입니다. */
    @Query(
        """
        select new com.footballay.core.infra.precheck.persistence.repository.PrecheckPollRow(
            p.id, p.provider, p.phase, p.requestedAt, p.durationMs, p.httpStatus, p.errorCode,
            p.rateLimitRemaining, p.contentHash, p.changed, p.summary, p.rawObjectKey
        )
        from FixturePrecheckPoll p
        where p.target.id = :targetId and (:provider is null or p.provider = :provider)
        order by p.requestedAt asc, p.id asc
        """,
    )
    fun findRows(
        targetId: Long,
        provider: PrecheckProvider?,
    ): List<PrecheckPollRow>

    /** 마지막으로 실제 호출한(건너뛰지 않은) poll. 다음 hash 비교와 rate limit 판단에 씁니다. */
    @Query(
        """
        select new com.footballay.core.infra.precheck.persistence.repository.PrecheckPollRow(
            p.id, p.provider, p.phase, p.requestedAt, p.durationMs, p.httpStatus, p.errorCode,
            p.rateLimitRemaining, p.contentHash, p.changed, p.summary, p.rawObjectKey
        )
        from FixturePrecheckPoll p
        where p.target.id = :targetId and p.provider = :provider and p.durationMs is not null
        order by p.requestedAt desc, p.id desc
        limit 1
        """,
    )
    fun findLastCalled(
        targetId: Long,
        provider: PrecheckProvider,
    ): PrecheckPollRow?

    /** 모든 target을 통틀어 가장 최근에 받은 rate limit 남은 횟수입니다. */
    @Query(
        """
        select new com.footballay.core.infra.precheck.persistence.repository.PrecheckRateLimitRow(
            p.target.id, p.requestedAt, p.rateLimitRemaining
        )
        from FixturePrecheckPoll p
        where p.provider = :provider and p.rateLimitRemaining is not null
        order by p.requestedAt desc, p.id desc
        limit 1
        """,
    )
    fun findLatestRateLimit(provider: PrecheckProvider): PrecheckRateLimitRow?

    @Query(
        "select count(p) from FixturePrecheckPoll p where p.target.id = :targetId and p.provider = :provider and p.durationMs is not null",
    )
    fun countCalls(
        targetId: Long,
        provider: PrecheckProvider,
    ): Long
}

data class PrecheckPollRow(
    val id: Long,
    val provider: PrecheckProvider,
    val phase: PrecheckPhase,
    val requestedAt: Instant,
    val durationMs: Int?,
    val httpStatus: Int?,
    val errorCode: String?,
    val rateLimitRemaining: Int?,
    val contentHash: String?,
    val changed: Boolean,
    val summary: String?,
    val rawObjectKey: String?,
)

data class PrecheckRateLimitRow(
    val targetId: Long,
    val requestedAt: Instant,
    val remaining: Int?,
)
