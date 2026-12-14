package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
interface FixturePrecheckRepository : JpaRepository<FixturePrecheck, Long> {
    fun findByProviderAndProviderFixtureIdIn(
        provider: PrecheckProvider,
        providerFixtureIds: Collection<Long>,
    ): List<FixturePrecheck>

    fun findByLeagueIdAndKickoffAtBetweenOrderByKickoffAtAsc(
        leagueId: Long,
        from: Instant,
        to: Instant,
    ): List<FixturePrecheck>

    @Query("select max(f.fetchedAt) from FixturePrecheck f where f.league.id = :leagueId")
    fun findLastFetchedAt(leagueId: Long): Instant?
}
