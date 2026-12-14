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
            p.rateLimitRemaining, p.contentHash, p.changed, p.summary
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
            p.rateLimitRemaining, p.contentHash, p.changed, p.summary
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

    /** 판정용. 원문(gzip)까지 읽으므로 경기 1개 단위로만 부릅니다. */
    fun findByTargetIdOrderByRequestedAtAscIdAsc(targetId: Long): List<FixturePrecheckPoll>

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
)
