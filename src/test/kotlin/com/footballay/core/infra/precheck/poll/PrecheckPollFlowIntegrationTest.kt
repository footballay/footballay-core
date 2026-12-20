package com.footballay.core.infra.precheck.poll

import com.fasterxml.jackson.module.kotlin.readValue
import com.footballay.core.infra.precheck.candidate.CandidateService
import com.footballay.core.infra.precheck.config.PrecheckProperties
import com.footballay.core.infra.precheck.evaluate.PrecheckReportService
import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.persistence.repository.LeaguePrecheckRepository
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import com.footballay.core.infra.precheck.source.CallRecord
import com.footballay.core.infra.precheck.source.PrecheckTestJson
import com.footballay.core.infra.precheck.source.SourceResult
import com.footballay.core.infra.precheck.source.apisports.ApiSportsObservationSource
import com.footballay.core.infra.precheck.source.apisports.ApiSportsPrecheckClient
import com.footballay.core.infra.precheck.source.apisports.AsFixtureResponse
import com.footballay.core.infra.precheck.source.apisports.AsLeagueFixturesCall
import com.footballay.core.infra.precheck.source.apisports.AsObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SmFixtureResponse
import com.footballay.core.infra.precheck.source.sportmonks.SmObservationMapper
import com.footballay.core.infra.precheck.source.sportmonks.SmScheduleCall
import com.footballay.core.infra.precheck.source.sportmonks.SmScheduleResponse
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksClient
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksObservationSource
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * 실제 PostgreSQL(V18·V19)에서 등록 → PRE → LIVE → POST → DONE 흐름을 돕니다.
 * 외부 호출은 실측 응답 JSON을 돌려주는 가짜 source로, S3는 메모리 저장소로 바꾸고, Quartz 등록은 호출 여부만 확인합니다.
 */
@Testcontainers
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PrecheckPollFlowIntegrationTest {
    @Autowired lateinit var em: EntityManager

    @Autowired lateinit var leagueRepository: LeaguePrecheckRepository

    @Autowired lateinit var fixtureRepository: FixturePrecheckRepository

    @Autowired lateinit var targetRepository: FixturePrecheckTargetRepository

    @Autowired lateinit var pollRepository: FixturePrecheckPollRepository

    @Autowired lateinit var transactionManager: PlatformTransactionManager

    private val objectMapper = PrecheckTestJson.objectMapper
    private val kickoff = Instant.parse("2026-12-14T20:00:00Z")
    private val properties =
        PrecheckProperties(enabled = true, sportmonks = PrecheckProperties.Sportmonks(apiToken = "t"))
    private val jobRegistrar = mockk<PrecheckJobRegistrar>(relaxed = true)
    private val smSource = mockk<SportmonksObservationSource>()
    private val asSource = mockk<ApiSportsObservationSource>()
    private val rawStore = InMemoryRawStore()

    private val smPreRaw = PrecheckTestJson.read("sm_fixture_19722060_pre.json")
    private val smFtRaw = PrecheckTestJson.read("sm_fixture_19735082_ft.json")
    private val asFtRaw = PrecheckTestJson.read("as_fixture_1575255_ft.json")

    /** 가짜 source의 호출 시각. poller 시계와 맞춥니다. */
    private var now: Instant = kickoff

    /** 가짜 source가 돌려줄 킥오프. 실측 JSON은 다른 경기라서 등록한 경기 킥오프로 덮어씁니다. */
    private var smObservedKickoff: Instant = kickoff
    private var asObservedKickoff: Instant = kickoff

    /** null이면 실측 JSON의 상태를 그대로 씁니다. */
    private var smObservedStatus: NormalizedStatus? = null
    private var asObservedStatus: NormalizedStatus? = null

    private lateinit var sm: FixturePrecheck
    private lateinit var apiSports: FixturePrecheck

    @BeforeEach
    fun setUp() {
        every { smSource.provider } returns PrecheckProvider.SPORTMONKS
        every { asSource.provider } returns PrecheckProvider.API_SPORTS
        val league = leagueRepository.findAll().single { it.sportmonksLeagueId == 8L }
        sm = fixtureRepository.save(candidate(league, PrecheckProvider.SPORTMONKS, 19722058L, kickoff))
        apiSports = fixtureRepository.save(candidate(league, PrecheckProvider.API_SPORTS, 1557512L, kickoff))
    }

    @Test
    @DisplayName("등록 → PRE → LIVE 양쪽 종료 → POST → DONE. 원문은 S3 키로 남고 종료 관측 시점에 판정이 저장된다")
    fun fullFlow() {
        val registeredAt = Instant.parse("2026-12-14T18:00:00Z")
        val result = registration(registeredAt).register(sm.id!!, apiSports.id!!)
        verify { jobRegistrar.scheduleInitial(result.targetId, kickoff, registeredAt) }
        assertThat(result.warnings).isEmpty()

        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 170)
        stubAs(asFtRaw)
        poller(Instant.parse("2026-12-14T18:35:00Z")).poll(result.targetId, PrecheckPhase.PRE)
        flush()

        assertThat(targetRepository.findById(result.targetId).get().status).isEqualTo(PrecheckTargetStatus.PRE)
        val prePolls = pollRepository.findRows(result.targetId, null)
        assertThat(prePolls).hasSize(2)
        val smPre = prePolls.single { it.provider == PrecheckProvider.SPORTMONKS }
        assertThat(smPre.changed).isTrue()
        assertThat(objectMapper.readValue<Map<String, Any?>>(smPre.summary!!)["lineupConfirmed"]).isEqualTo(true)
        assertThat(
            smPre.rawObjectKey,
        ).startsWith("precheck/raw/sportmonks/${result.targetId}/20261214T183500.000Z_PRE_")
        assertThat(RawContent.gunzip(rawStore.get(smPre.rawObjectKey!!))).isEqualTo(smPreRaw)

        // 같은 내용을 다시 받으면 changed=false
        poller(Instant.parse("2026-12-14T18:40:00Z")).poll(result.targetId, PrecheckPhase.PRE)
        flush()
        assertThat(pollRepository.findRows(result.targetId, PrecheckProvider.SPORTMONKS).last().changed).isFalse()

        stubSm(smFtRaw, PrecheckPhase.LIVE, remaining = 150)
        stubSm(smFtRaw, PrecheckPhase.POST, remaining = 175)
        val liveAt = Instant.parse("2026-12-14T21:55:00Z")
        poller(liveAt).poll(result.targetId, PrecheckPhase.LIVE)
        flush()

        val afterLive = targetRepository.findById(result.targetId).get()
        assertThat(afterLive.status).isEqualTo(PrecheckTargetStatus.POST)
        val state = objectMapper.readValue<PrecheckTargetState>(afterLive.state!!)
        assertThat(state.liveEndReason).isEqualTo("BOTH_FINISHED")
        assertThat(state.smFinishedAt).isNotNull()
        assertThat(state.asFinishedAt).isNotNull()
        verify { jobRegistrar.unschedulePre(result.targetId) }
        verify { jobRegistrar.switchToPost(result.targetId, liveAt) }

        // 종료 관측 시점에 S3 원문 전체로 판정해 target.report에 저장한다.
        assertThat(afterLive.reportComputedAt).isNotNull()
        val report = objectMapper.readTree(afterLive.report)
        assertThat(report.at("/comparison/finalScore/SPORTMONKS").asText()).isEqualTo("0-3")
        assertThat(report.at("/providers/SPORTMONKS/issues/substitutionDirection/playerIsIn").asInt()).isEqualTo(8)
        assertThat(report.at("/providers/API_SPORTS/api/calls").asInt()).isEqualTo(3)

        // 구간이 넘어간 뒤 남은 LIVE trigger가 울려도 호출하지 않는다.
        poller(Instant.parse("2026-12-14T21:55:30Z")).poll(result.targetId, PrecheckPhase.LIVE)
        flush()
        assertThat(pollRepository.findRows(result.targetId, null)).hasSize(6)

        poller(Instant.parse("2026-12-15T22:00:00Z")).poll(result.targetId, PrecheckPhase.POST, lastCheckpoint = true)
        flush()

        val done = targetRepository.findById(result.targetId).get()
        assertThat(done.status).isEqualTo(PrecheckTargetStatus.DONE)
        assertThat(done.smCallCount).isEqualTo(4)
        assertThat(done.asCallCount).isEqualTo(4)
        verify { jobRegistrar.delete(result.targetId) }
    }

    @Test
    @DisplayName("직전 Sportmonks 응답의 남은 호출이 20 미만이면 호출하지 않고 건너뜀을 기록한다")
    fun skipsSportmonksWhenRateLimitLow() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 10)
        stubAs(asFtRaw)
        poller(Instant.parse("2026-12-14T18:35:00Z")).poll(targetId, PrecheckPhase.PRE)
        poller(Instant.parse("2026-12-14T18:40:00Z")).poll(targetId, PrecheckPhase.PRE)
        flush()

        val smPolls = pollRepository.findRows(targetId, PrecheckProvider.SPORTMONKS)
        assertThat(smPolls.map { it.errorCode }).containsExactly(null, "SKIPPED_RATE_LIMIT")
        verify(exactly = 1) { smSource.observe(any(), any()) }
        assertThat(pollRepository.countCalls(targetId, PrecheckProvider.SPORTMONKS)).isEqualTo(1)
    }

    @Test
    @DisplayName("같은 경기 중복 등록과 LIVE 구간이 겹치는 등록을 거부한다")
    fun rejectsDuplicateAndOverlappingTargets() {
        val service = registration(Instant.parse("2026-12-14T18:00:00Z"))
        service.register(sm.id!!, apiSports.id!!)

        assertThatThrownBy { service.register(sm.id!!, apiSports.id!!) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("같은 경기")

        val league = sm.league
        val otherSm =
            fixtureRepository.save(
                candidate(league, PrecheckProvider.SPORTMONKS, 1L, kickoff.plusSeconds(3600)),
            )
        val otherAs =
            fixtureRepository.save(
                candidate(league, PrecheckProvider.API_SPORTS, 2L, kickoff.plusSeconds(3600)),
            )
        assertThatThrownBy { service.register(otherSm.id!!, otherAs.id!!) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("LIVE 구간")
    }

    @Test
    @DisplayName("PRE 응답에서 두 provider 킥오프가 모두 늦춰지면 후보 킥오프를 고치고 trigger를 다시 건다")
    fun reschedulesWhenPreObservesLaterKickoff() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        val moved = kickoff.plusSeconds(3600)
        smObservedKickoff = moved
        asObservedKickoff = moved
        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 170)
        stubAs(asFtRaw)

        val at = Instant.parse("2026-12-14T18:35:00Z")
        poller(at).poll(targetId, PrecheckPhase.PRE)
        flush()

        assertThat(fixtureRepository.findById(sm.id!!).get().kickoffAt).isEqualTo(moved)
        assertThat(fixtureRepository.findById(apiSports.id!!).get().kickoffAt).isEqualTo(moved)
        verify { jobRegistrar.reschedule(targetId, moved, at) }
    }

    @Test
    @DisplayName("한 provider만 킥오프를 늦추면 후보만 고치고, 이른 쪽 킥오프가 그대로라 trigger는 다시 걸지 않는다")
    fun keepsScheduleWhenEarlierKickoffUnchanged() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        smObservedKickoff = kickoff.plusSeconds(3600)
        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 170)
        stubAs(asFtRaw)

        poller(Instant.parse("2026-12-14T18:35:00Z")).poll(targetId, PrecheckPhase.PRE)
        flush()

        assertThat(fixtureRepository.findById(sm.id!!).get().kickoffAt).isEqualTo(kickoff.plusSeconds(3600))
        verify(exactly = 0) { jobRegistrar.reschedule(any(), any(), any()) }
    }

    @Test
    @DisplayName("PRE에서 두 provider가 모두 연기를 알리면 NOT_PLAYED로 끝내고 job을 지운다")
    fun finishesAsNotPlayedInPre() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        smObservedStatus = NormalizedStatus.POSTPONED
        asObservedStatus = NormalizedStatus.POSTPONED
        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 170)
        stubAs(asFtRaw)

        poller(Instant.parse("2026-12-14T18:35:00Z")).poll(targetId, PrecheckPhase.PRE)
        flush()

        assertThat(targetRepository.findById(targetId).get().status).isEqualTo(PrecheckTargetStatus.NOT_PLAYED)
        verify { jobRegistrar.delete(targetId) }
    }

    @Test
    @DisplayName("PRE에서 한 provider만 연기를 알리면 끝내지 않고 계속 관측한다")
    fun keepsObservingWhenOnlyOneProviderPostpones() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        smObservedStatus = NormalizedStatus.POSTPONED
        asObservedStatus = NormalizedStatus.NOT_STARTED
        stubSm(smPreRaw, PrecheckPhase.PRE, remaining = 170)
        stubAs(asFtRaw)

        poller(Instant.parse("2026-12-14T18:35:00Z")).poll(targetId, PrecheckPhase.PRE)
        flush()

        assertThat(targetRepository.findById(targetId).get().status).isEqualTo(PrecheckTargetStatus.PRE)
        verify(exactly = 0) { jobRegistrar.delete(any()) }
    }

    @Test
    @DisplayName("LIVE에서 두 provider가 모두 취소를 알리면 NOT_PLAYED로 끝낸다")
    fun finishesAsNotPlayedInLive() {
        val targetId = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        smObservedStatus = NormalizedStatus.CANCELLED
        asObservedStatus = NormalizedStatus.CANCELLED
        stubSm(smFtRaw, PrecheckPhase.LIVE, remaining = 150)
        stubAs(asFtRaw)

        poller(Instant.parse("2026-12-14T20:00:30Z")).poll(targetId, PrecheckPhase.LIVE)
        flush()

        assertThat(targetRepository.findById(targetId).get().status).isEqualTo(PrecheckTargetStatus.NOT_PLAYED)
        verify { jobRegistrar.delete(targetId) }
        verify(exactly = 0) { jobRegistrar.switchToPost(any(), any()) }
    }

    @Test
    @DisplayName("후보 갱신에서 등록된 경기의 킥오프가 바뀌면 trigger를 다시 걸고 결과에 target id를 남긴다")
    fun refreshReschedulesMovedTarget() {
        val targetId = registration(Instant.parse("2026-12-10T00:00:00Z")).register(sm.id!!, apiSports.id!!).targetId
        flush()
        val moved = kickoff.plusSeconds(2 * 3600)
        val smClient = mockk<SportmonksClient>()
        val asClient = mockk<ApiSportsPrecheckClient>()
        every { smClient.fetchSeasonSchedule(any()) } returns
            SmScheduleCall(
                objectMapper.readValue(
                    """{"data":[{"fixtures":[{"id":19722058,"starting_at_timestamp":${moved.epochSecond}}]}]}""",
                    SmScheduleResponse::class.java,
                ),
                null,
            )
        every { asClient.fetchFixturesOfLeague(any(), any()) } returns
            AsLeagueFixturesCall(
                objectMapper.readValue(
                    """{"response":[{"fixture":{"id":1557512,"timestamp":${moved.epochSecond}}}]}""",
                    AsFixtureResponse::class.java,
                ),
                null,
            )
        val refreshedAt = Instant.parse("2026-12-14T13:30:00Z")
        val service =
            CandidateService(
                properties,
                leagueRepository,
                fixtureRepository,
                targetRepository,
                registration(refreshedAt),
                smClient,
                asClient,
                TransactionTemplate(transactionManager),
                fixed(refreshedAt),
            )

        val result = service.refresh(sm.league.id!!)

        assertThat(result.rescheduledTargetIds).containsExactly(targetId)
        verify { jobRegistrar.reschedule(targetId, moved, refreshedAt) }
    }

    @Test
    @DisplayName("킥오프가 15분 넘게 다르면 경고와 함께 등록한다")
    fun warnsOnKickoffGap() {
        apiSports.kickoffAt = kickoff.plusSeconds(20 * 60)
        fixtureRepository.save(apiSports)

        val result = registration(Instant.parse("2026-12-14T18:00:00Z")).register(sm.id!!, apiSports.id!!)

        assertThat(result.warnings).singleElement().asString().contains("20분")
        assertThat(result.kickoffAt).isEqualTo(kickoff)
    }

    private fun registration(now: Instant) =
        TargetRegistrationService(properties, fixtureRepository, targetRepository, jobRegistrar, fixed(now))

    private fun poller(at: Instant): PrecheckPoller {
        now = at
        val reportService = PrecheckReportService(targetRepository, pollRepository, rawStore, objectMapper, fixed(at))
        return PrecheckPoller(
            properties,
            targetRepository,
            pollRepository,
            fixtureRepository,
            registration(at),
            smSource,
            asSource,
            jobRegistrar,
            rawStore,
            reportService,
            objectMapper,
            fixed(at),
        )
    }

    private fun stubSm(
        raw: String,
        phase: PrecheckPhase,
        remaining: Int,
    ) {
        val fixture = objectMapper.readValue(raw, SmFixtureResponse::class.java).data!!
        every { smSource.observe(19722058L, phase) } answers {
            SourceResult(
                observation =
                    SmObservationMapper
                        .map(fixture, now, SportmonksObservationSource.includeFor(phase))
                        .let {
                            it.copy(scheduledKickoffAt = smObservedKickoff, status = smObservedStatus ?: it.status)
                        },
                rawJson = raw,
                call = CallRecord(now, 900, 200, null, remaining),
            )
        }
    }

    private fun stubAs(raw: String) {
        val fixture = objectMapper.readValue(raw, AsFixtureResponse::class.java).response!!.single()
        every { asSource.observe(1557512L, any()) } answers {
            SourceResult(
                observation =
                    AsObservationMapper
                        .map(fixture, 1557512L, now)
                        .let {
                            it.copy(scheduledKickoffAt = asObservedKickoff, status = asObservedStatus ?: it.status)
                        },
                rawJson = raw,
                call = CallRecord(now, 600, 200, null, 7000),
            )
        }
    }

    private fun flush() {
        em.flush()
        em.clear()
    }

    private fun fixed(now: Instant) = Clock.fixed(now, ZoneOffset.UTC)

    private fun candidate(
        league: com.footballay.core.infra.precheck.persistence.entity.LeaguePrecheck,
        provider: PrecheckProvider,
        providerFixtureId: Long,
        kickoffAt: Instant,
    ) = FixturePrecheck(
        league = league,
        provider = provider,
        providerFixtureId = providerFixtureId,
        kickoffAt = kickoffAt,
        homeTeamName = "Hull City",
        awayTeamName = "Tottenham",
        fetchedAt = Instant.parse("2026-12-14T13:00:00Z"),
    )

    private class InMemoryRawStore : PrecheckRawStore {
        private val objects = mutableMapOf<String, ByteArray>()

        override fun put(
            key: String,
            gzip: ByteArray,
        ) {
            objects[key] = gzip
        }

        override fun get(key: String): ByteArray = objects.getValue(key)
    }

    companion object {
        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"))

        @DynamicPropertySource
        @JvmStatic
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
