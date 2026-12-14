package com.footballay.core.infra.precheck.persistence

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.model.PrecheckFindingKind
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckFinding
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckPoll
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckTarget
import com.footballay.core.infra.precheck.persistence.entity.LeaguePrecheck
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckFindingRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.persistence.repository.LeaguePrecheckRepository
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.time.Instant

/** 실제 PostgreSQL에 V18 migration을 적용하고 pre-check 엔티티가 그 스키마로 저장·조회되는지 검증합니다. */
@Testcontainers
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PrecheckPersistenceIntegrationTest {
    @Autowired lateinit var em: EntityManager

    @Autowired lateinit var leagueRepository: LeaguePrecheckRepository

    @Autowired lateinit var fixtureRepository: FixturePrecheckRepository

    @Autowired lateinit var targetRepository: FixturePrecheckTargetRepository

    @Autowired lateinit var pollRepository: FixturePrecheckPollRepository

    @Autowired lateinit var findingRepository: FixturePrecheckFindingRepository

    private val objectMapper = ObjectMapper()
    private val now = Instant.parse("2026-12-14T12:00:00Z")

    @Test
    @DisplayName("V18은 Premier League와 Bundesliga 리그 짝을 seed한다")
    fun seedsComparedLeagues() {
        val leagues = leagueRepository.findAll().associateBy { it.name }

        assertThat(leagues.keys).containsExactlyInAnyOrder("Premier League", "Bundesliga")
        leagues.getValue("Premier League").let {
            assertThat(
                listOf(it.sportmonksLeagueId, it.sportmonksSeasonId, it.apisportsLeagueId),
            ).containsExactly(8L, 28083L, 39L)
            assertThat(it.apisportsSeason).isEqualTo(2026)
        }
        leagues.getValue("Bundesliga").let {
            assertThat(
                listOf(it.sportmonksLeagueId, it.sportmonksSeasonId, it.apisportsLeagueId),
            ).containsExactly(82L, 28321L, 78L)
            assertThat(it.apisportsSeason).isEqualTo(2026)
        }
    }

    @Test
    @DisplayName("후보, 짝, 호출 기록, 판정 결과가 jsonb 값을 포함해 저장되고 다시 읽힌다")
    fun persistsTargetGraphWithJsonColumns() {
        val league = premierLeague()
        val asFixture = fixtureRepository.save(candidate(league, PrecheckProvider.API_SPORTS, 1557510L))
        val smFixture = fixtureRepository.save(candidate(league, PrecheckProvider.SPORTMONKS, 19722060L))
        val target =
            targetRepository.save(
                FixturePrecheckTarget(
                    apisportsFixture = asFixture,
                    sportmonksFixture = smFixture,
                    status = PrecheckTargetStatus.LIVE,
                    state = """{"firstSeen":{"score:0-1":"2026-12-13T18:57:10Z"}}""",
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        pollRepository.save(
            FixturePrecheckPoll(
                target = target,
                provider = PrecheckProvider.SPORTMONKS,
                phase = PrecheckPhase.LIVE,
                requestedAt = now,
                durationMs = 420,
                httpStatus = 200,
                rateLimitRemaining = 140,
                contentHash = "abc",
                changed = true,
                rawObjectKey = "precheck/raw/sportmonks/1/x.json.gz",
                summary = """{"minute":26,"score":"0-1"}""",
            ),
        )
        findingRepository.save(
            FixturePrecheckFinding(
                target = target,
                provider = PrecheckProvider.SPORTMONKS,
                kind = PrecheckFindingKind.METRIC,
                code = "G2-SCORE-LAG",
                value = """{"seconds":57}""",
                firstSeenAt = now,
                lastSeenAt = now,
            ),
        )
        em.flush()
        em.clear()

        val loaded = targetRepository.findById(target.id!!).orElseThrow()
        assertThat(loaded.status).isEqualTo(PrecheckTargetStatus.LIVE)
        assertThat(loaded.apisportsFixture.providerFixtureId).isEqualTo(1557510L)
        assertThat(loaded.sportmonksFixture.homeTeamName).isEqualTo("Crystal Palace")
        assertThat(objectMapper.readTree(loaded.state))
            .isEqualTo(objectMapper.readTree("""{"firstSeen":{"score:0-1":"2026-12-13T18:57:10Z"}}"""))
        val poll = pollRepository.findAll().single()
        assertThat(
            objectMapper.readTree(poll.summary),
        ).isEqualTo(objectMapper.readTree("""{"minute":26,"score":"0-1"}"""))
        assertThat(poll.rateLimitRemaining).isEqualTo(140)
        val finding = findingRepository.findAll().single()
        assertThat(finding.locationKey).isEmpty()
        assertThat(objectMapper.readTree(finding.value)).isEqualTo(objectMapper.readTree("""{"seconds":57}"""))
    }

    @Test
    @DisplayName("같은 provider의 같은 경기 id는 후보로 두 번 저장할 수 없다")
    fun rejectsDuplicateCandidatePerProvider() {
        val league = premierLeague()
        fixtureRepository.saveAndFlush(candidate(league, PrecheckProvider.SPORTMONKS, 19722060L))

        assertThatThrownBy { fixtureRepository.saveAndFlush(candidate(league, PrecheckProvider.SPORTMONKS, 19722060L)) }
            .isInstanceOf(DataIntegrityViolationException::class.java)
    }

    private fun premierLeague(): LeaguePrecheck = leagueRepository.findAll().single { it.sportmonksLeagueId == 8L }

    private fun candidate(
        league: LeaguePrecheck,
        provider: PrecheckProvider,
        providerFixtureId: Long,
    ) = FixturePrecheck(
        league = league,
        provider = provider,
        providerFixtureId = providerFixtureId,
        kickoffAt = Instant.parse("2026-12-13T19:00:00Z"),
        homeTeamName = "Crystal Palace",
        awayTeamName = "Manchester United",
        fetchedAt = now,
    )

    companion object {
        @Container
        @JvmStatic
        val postgres =
            PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"))
                .withDatabaseName("footballay_precheck_test")
                .withUsername("test")
                .withPassword("test")

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("spring.datasource.driver-class-name") { "org.postgresql.Driver" }
            registry.add("spring.flyway.enabled") { "true" }
            registry.add("spring.jpa.hibernate.ddl-auto") { "none" }
        }
    }
}
