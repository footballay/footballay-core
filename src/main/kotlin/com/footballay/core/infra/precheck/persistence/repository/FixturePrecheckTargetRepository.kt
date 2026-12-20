package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
interface FixturePrecheckTargetRepository : JpaRepository<FixturePrecheckTarget, Long> {
    @Query(
        """
        select t from FixturePrecheckTarget t
        join fetch t.sportmonksFixture
        join fetch t.apisportsFixture
        where t.status in :statuses
        order by t.id desc
        """,
    )
    fun findWithFixturesByStatusIn(statuses: Collection<PrecheckTargetStatus>): List<FixturePrecheckTarget>

    @Query(
        """
        select t from FixturePrecheckTarget t
        join fetch t.sportmonksFixture
        join fetch t.apisportsFixture
        order by t.id desc
        """,
    )
    fun findAllWithFixtures(): List<FixturePrecheckTarget>

    @Query(
        """
        select t from FixturePrecheckTarget t
        join fetch t.sportmonksFixture
        join fetch t.apisportsFixture
        where t.id = :id
        """,
    )
    fun findWithFixturesById(id: Long): FixturePrecheckTarget?

    @Query(
        """
        select new com.footballay.core.infra.precheck.persistence.repository.PrecheckStatusCount(t.status, count(t))
        from FixturePrecheckTarget t
        group by t.status
        """,
    )
    fun countByStatus(): List<PrecheckStatusCount>

    @Modifying
    @Transactional
    @Query(
        value = """
            update fixture_precheck_target
            set report = cast(:report as jsonb), report_computed_at = :computedAt
            where id = :id
        """,
        nativeQuery = true,
    )
    fun updateReport(
        id: Long,
        report: String,
        computedAt: Instant,
    ): Int
}

data class PrecheckStatusCount(
    val status: PrecheckTargetStatus,
    val count: Long,
)
