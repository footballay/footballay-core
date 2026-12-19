package com.footballay.core.infra.matchcollect

import com.footballay.core.domain.fixture.FixtureStatusCode
import com.footballay.core.domain.league.MatchCollect
import com.footballay.core.infra.persistence.core.entity.FixtureCore
import com.footballay.core.infra.persistence.core.entity.LeagueCore
import com.footballay.core.infra.persistence.core.entity.LeagueSeasonCore
import com.footballay.core.infra.persistence.core.read.MatchRecollectTarget
import com.footballay.core.infra.persistence.core.repository.FixtureCoreRepository
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MatchRecollectTargetQueryTest {
    @Autowired
    private lateinit var repository: FixtureCoreRepository

    @PersistenceContext
    private lateinit var em: EntityManager

    private val now = Instant.parse("2026-12-19T10:00:00Z")
    private val from = now.minus(Duration.ofDays(7))
    private val to = now.minus(Duration.ofHours(24))
    private val inWindow = now.minus(Duration.ofDays(2))

    @Test
    fun `경기 수집 리그의 경기와 수집 안 하는 리그의 available 경기만 대상이다`() {
        val live = season(league("live", available = true, MatchCollect.LIVE))
        val finished = season(league("finished", available = true, MatchCollect.FINISHED))
        val none = season(league("none", available = true, MatchCollect.NONE))
        val off = season(league("off", available = false, MatchCollect.LIVE))

        fixture("live-fixture", live, inWindow)
        fixture("finished-fixture", finished, inWindow)
        fixture("none-available", none, inWindow, available = true)
        fixture("none-plain", none, inWindow)
        fixture("off-league-plain", off, inWindow)
        fixture("off-league-available", off, inWindow, available = true)
        em.flush()
        em.clear()

        val targets = repository.findMatchRecollectTargets(from, to, MatchCollect.NONE)

        assertThat(targets.map { it.uid })
            .containsExactlyInAnyOrder("live-fixture", "finished-fixture", "none-available", "off-league-available")
        assertThat(
            targets,
        ).contains(MatchRecollectTarget("none-available", true), MatchRecollectTarget("live-fixture", false))
    }

    @Test
    fun `킥오프가 기간 밖이면 대상이 아니다`() {
        val live = season(league("live", available = true, MatchCollect.LIVE))
        fixture("too-recent", live, now.minus(Duration.ofHours(23)))
        fixture("edge-to", live, to)
        fixture("edge-from", live, from)
        fixture("too-old", live, now.minus(Duration.ofDays(8)))
        fixture("no-kickoff", live, null)
        em.flush()
        em.clear()

        val targets = repository.findMatchRecollectTargets(from, to, MatchCollect.NONE)

        assertThat(targets.map { it.uid }).containsExactly("edge-from")
    }

    private fun league(
        uid: String,
        available: Boolean,
        matchCollect: MatchCollect,
    ) = LeagueCore(uid = "recollect-$uid", name = uid, available = available, matchCollect = matchCollect)
        .also { em.persist(it) }

    private fun season(league: LeagueCore) =
        LeagueSeasonCore(league = league, seasonYear = 2026, current = true).also { em.persist(it) }

    private fun fixture(
        uid: String,
        season: LeagueSeasonCore,
        kickoff: Instant?,
        available: Boolean = false,
    ) = FixtureCore(
        uid = uid,
        kickoff = kickoff,
        statusText = "Match Finished",
        statusCode = FixtureStatusCode.FT,
        leagueSeason = season,
        homeTeam = null,
        awayTeam = null,
    ).also {
        it.available = available
        em.persist(it)
    }
}
