package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository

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
}
