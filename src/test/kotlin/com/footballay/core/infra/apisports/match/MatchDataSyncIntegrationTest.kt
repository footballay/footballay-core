package com.footballay.core.infra.apisports.match

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.module.kotlin.readValue
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.model.match.FixtureLineupModel
import com.footballay.core.infra.apisports.backbone.extractor.ApiSportsFixturePlayerCollector
import com.footballay.core.infra.apisports.shared.fetch.impl.ApiSportsV3MockFetcher
import com.footballay.core.infra.dispatcher.match.MatchDataSyncDispatcher
import com.footballay.core.infra.dispatcher.match.MatchDataSyncResult
import com.footballay.core.infra.facade.ApiSportsBackboneSyncFacade
import com.footballay.core.infra.persistence.apisports.entity.FixtureApiSports
import com.footballay.core.infra.persistence.apisports.entity.PlayerApiSports
import com.footballay.core.infra.persistence.apisports.entity.TeamApiSports
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchPlayerStatistics
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchTeam
import com.footballay.core.infra.persistence.apisports.repository.FixtureApiSportsRepository
import com.footballay.core.infra.persistence.apisports.repository.PlayerApiSportsRepository
import com.footballay.core.infra.persistence.apisports.repository.TeamApiSportsRepository
import com.footballay.core.infra.persistence.core.entity.PlayerCore
import com.footballay.core.infra.persistence.core.entity.TeamCore
import com.footballay.core.infra.persistence.core.entity.TeamPlayerCore
import com.footballay.core.infra.persistence.core.repository.PlayerCoreRepository
import com.footballay.core.infra.persistence.core.repository.TeamPlayerCoreRepository
import com.footballay.core.infra.query.MatchDataQueryServiceImpl
import com.footballay.core.infra.util.UidGenerator
import com.footballay.core.logger
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.transaction.annotation.Transactional

/**
 * Match 데이터 저장 전체 흐름 통합 테스트
 *
 * **테스트 범위:**
 * - Core-Api(Backbone)-Match 전체 구조 검증
 * - Fixture UID → Provider 선택 → Match 저장 전체 워크플로우
 * - 각 단계별 독립 에러 처리 검증
 * - 엔티티 연관관계 무결성 검증
 *
 * **테스트 데이터:**
 * - Fixture: 1208397L (Manchester United vs Aston Villa)
 * - 데이터 소스: ApiSportsV3MockFetcher + apisports_fixture.json
 *
 * **사전 조건:**
 * - League(39L), Team(33L, 66L), Fixture(1208397L) Backbone 캐싱
 * - Player Core/Api 사전 저장
 * - FixtureCore.available = true
 *
 * **검증 항목:**
 * - MatchTeam (home/away, formation, color)
 * - MatchPlayer (선발/후보, lineup 정보)
 * - MatchEvent (sequence 순서, player 연결)
 * - PlayerStats (1:1 관계, 통계 값)
 * - TeamStats (XG 리스트, 팀 통계)
 *
 * @author AI generated, physickskim
 */
@SpringBootTest
@ActiveProfiles("test", "mockapi")
@Transactional
@DisplayName("Match 데이터 저장 전체 흐름 통합 테스트")
class MatchDataSyncIntegrationTest {
    @Autowired private lateinit var teamApiSportsRepository: TeamApiSportsRepository
    private val log = logger()

    @Autowired private lateinit var playerApiSportsRepository: PlayerApiSportsRepository

    @Autowired private lateinit var objectMapper: ObjectMapper

    @Autowired private lateinit var syncFacade: ApiSportsMatchEntitySyncFacade

    @Autowired private lateinit var queryService: MatchDataQueryServiceImpl

    @Autowired
    private lateinit var apiSportsBackboneSyncFacade: ApiSportsBackboneSyncFacade

    @Autowired
    private lateinit var matchDataSyncDispatcher: MatchDataSyncDispatcher

    @Autowired
    private lateinit var fixtureApiSportsRepository: FixtureApiSportsRepository

    @PersistenceContext
    private lateinit var em: EntityManager

    @MockitoSpyBean
    private lateinit var mockFetcher: ApiSportsV3MockFetcher

    @Autowired
    private lateinit var playerCoreRepository: PlayerCoreRepository

    @Autowired
    private lateinit var teamPlayerCoreRepository: TeamPlayerCoreRepository

    @Autowired
    private lateinit var playerCollector: ApiSportsFixturePlayerCollector

    @Autowired
    private lateinit var uidGenerator: UidGenerator

    companion object {
        private const val TEST_FIXTURE_API_ID = 1208397L // Man Utd vs Aston Villa
        private const val TEST_LEAGUE_API_ID = 39L // Premier League
        private const val TEST_SEASON = 2024
        private const val HOME_TEAM_API_ID = 33L // Manchester United
        private const val AWAY_TEAM_API_ID = 66L // Aston Villa
    }

    private lateinit var testFixtureUid: String

    @BeforeEach
    fun setUp() {
        log.info("========================================")
        log.info("Match 데이터 저장 통합 테스트 사전 준비 시작")
        log.info("========================================")

        // 1. League 캐싱
        log.info("[1/5] League 캐싱 시작...")
        val leagueCount = apiSportsBackboneSyncFacade.syncCurrentLeagues()
        log.info("[1/5] League 캐싱 완료: ${leagueCount}개 저장")

        // 2. Team 캐싱
        log.info("[2/5] Team 캐싱 시작...")
        val teamCount = apiSportsBackboneSyncFacade.syncTeamsOfLeagueWithCurrentSeason(TEST_LEAGUE_API_ID)
        log.info("[2/5] Team 캐싱 완료: ${teamCount}개 저장")

        // 3. Fixture 캐싱
        log.info("[3/5] Fixture 캐싱 시작...")
        val fixtureCount = apiSportsBackboneSyncFacade.syncFixturesOfLeagueWithSeason(TEST_LEAGUE_API_ID, TEST_SEASON)
        log.info("[3/5] Fixture 캐싱 완료: ${fixtureCount}개 저장")

        em.flush()
        em.clear()

        // 4. FixtureCore available 활성화
        log.info("[4/5] FixtureCore available 활성화 중...")
        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)
        assertThat(fixture).isNotNull
        assertThat(fixture!!.core).isNotNull

        testFixtureUid = fixture.core!!.uid
        fixture.core!!.available = true
        em.flush()
        em.clear()
        log.info("[4/5] FixtureCore available 활성화 완료: UID = $testFixtureUid")

        // 5. 사전 준비 완료 검증
        log.info("[5/5] 사전 준비 검증 중...")
        val verifyFixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)
        assertThat(verifyFixture).isNotNull
        assertThat(verifyFixture!!.core?.available).isTrue()
        assertThat(verifyFixture.core?.homeTeam).isNotNull
        assertThat(verifyFixture.core?.awayTeam).isNotNull
        log.info("[5/5] 사전 준비 검증 완료")
        log.info("  - Fixture UID: ${verifyFixture.core?.uid}")
        log.info(
            "  - Home Team: ${verifyFixture.core?.homeTeam?.name} (API ID: ${providerFor(
                verifyFixture.core?.homeTeam,
            )?.apiId})",
        )
        log.info(
            "  - Away Team: ${verifyFixture.core?.awayTeam?.name} (API ID: ${providerFor(
                verifyFixture.core?.awayTeam,
            )?.apiId})",
        )

        log.info("========================================")
        log.info("사전 준비 완료 - 이제 Match 저장 테스트 시작")
        log.info("========================================")
    }

    @ParameterizedTest
    @CsvSource(
        "true, true, null",
        "true, true, missing",
        "true, true, fields-null",
        "true, false, present",
        "false, true, present",
        "false, false, null",
    )
    @DisplayName("포메이션·그리드와 코치 정보가 없어도 나머지 라인업을 저장하고 조회한다")
    fun nullableLineupPreservesPlayers(
        formationNull: Boolean,
        gridNull: Boolean,
        coachState: String,
    ) {
        val response = mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID)
        val tree = objectMapper.valueToTree<ObjectNode>(response)
        val lineups = tree["response"][0]["lineups"]
        for (lineup in lineups) {
            lineup as ObjectNode
            if (formationNull) lineup.putNull("formation")
            when (coachState) {
                "null" -> lineup.putNull("coach")
                "missing" -> lineup.remove("coach")
                "fields-null" ->
                    lineup.set<ObjectNode>(
                        "coach",
                        objectMapper.createObjectNode().putNull("id").putNull("name").putNull("photo"),
                    )
            }
            for (group in listOf("startXI", "substitutes")) {
                for (entry in lineup[group]) {
                    if (gridNull) (entry["player"] as ObjectNode).putNull("grid")
                }
            }
        }
        val parsed = objectMapper.readValue<ApiSportsFixtureSingle>(tree.toString())
        syncAndAssertLineup(parsed)
    }

    @ParameterizedTest
    @ValueSource(strings = ["home-formation", "away-coach", "one-grid"])
    @DisplayName("한 팀이나 한 선수의 정보 누락이 나머지 정상 데이터에 전파되지 않는다")
    fun isolatedNullDoesNotAffectOtherLineupData(missing: String) {
        val baseline = mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID)
        val tree = objectMapper.valueToTree<ObjectNode>(baseline)
        val lineups = tree["response"][0]["lineups"]
        when (missing) {
            "home-formation" -> (lineups[0] as ObjectNode).putNull("formation")
            "away-coach" -> (lineups[1] as ObjectNode).remove("coach")
            "one-grid" -> (lineups[0]["startXI"][0]["player"] as ObjectNode).putNull("grid")
        }
        syncAndAssertLineup(objectMapper.readValue(tree.toString()))
    }

    @Test
    @DisplayName("정상·일부 null·정상 반복 수집에서도 선수 식별자와 이벤트·통계 연결을 유지한다")
    fun repeatedNullableLineupPreservesIdentityAndRelatedData() {
        val baseline = mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID)
        // 이 사례는 정상 ID 선수의 반복 수집이며, Backbone 미수집에 따른 매칭 문제와 구분합니다.
        playerApiSportsRepository.saveAll(
            baseline.response.first().lineups.flatMap { it.startXI + it.substitutes }.map {
                PlayerApiSports(apiId = requireNotNull(it.player.id), name = it.player.name)
            },
        )
        em.flush()
        em.clear()
        val original = syncAndAssertLineup(baseline)
        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        val identities =
            (fixture.homeTeam!!.players + fixture.awayTeam!!.players)
                .associate { it.matchPlayerUid to it.id }
        val events = (queryService.getFixtureEvents(testFixtureUid) as DomainResult.Success).value
        val statistics = (queryService.getFixtureStatistics(testFixtureUid) as DomainResult.Success).value
        val firstPlayer = baseline.response.first().lineups.first().startXI.first().player
        assertThat(firstPlayer.grid).isNotNull()
        assertThat(original.lineup.home!!.formation).isNotNull()

        val tree = objectMapper.valueToTree<ObjectNode>(baseline)
        val home = tree["response"][0]["lineups"][0] as ObjectNode
        home.putNull("formation")
        home.remove("coach")
        (home["startXI"][0]["player"] as ObjectNode).putNull("grid")
        val missing = objectMapper.readValue<ApiSportsFixtureSingle>(tree.toString())
        val expectedMissing =
            original.copy(
                lineup =
                    original.lineup.copy(
                        home =
                            original.lineup.home!!.copy(
                                formation = null,
                                players =
                                    original.lineup.home!!.players.map {
                                        if (it.number == firstPlayer.number) it.copy(grid = null) else it
                                    },
                            ),
                    ),
            )

        for ((response, expected) in listOf(missing to expectedMissing, baseline to original)) {
            assertThat(syncAndAssertLineup(response)).isEqualTo(expected)
            val saved = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
            assertThat(
                (saved.homeTeam!!.players + saved.awayTeam!!.players)
                    .associate { it.matchPlayerUid to it.id },
            ).isEqualTo(identities)
            assertThat((queryService.getFixtureEvents(testFixtureUid) as DomainResult.Success).value).isEqualTo(events)
            assertThat(
                (queryService.getFixtureStatistics(testFixtureUid) as DomainResult.Success).value,
            ).isEqualTo(statistics)
        }
    }

    private fun syncAndAssertLineup(response: ApiSportsFixtureSingle): FixtureLineupModel {
        val result = syncFacade.syncFixtureMatchEntities(FullMatchSyncDto.of(response))
        assertThat(result).describedAs("Sync result: %s", result).isNotInstanceOf(MatchDataSyncResult.Error::class.java)
        em.flush()
        em.clear()

        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        val model = (queryService.getFixtureLineup(testFixtureUid) as DomainResult.Success).value
        val persistedTeams = listOf(fixture.homeTeam!!, fixture.awayTeam!!)
        val queriedTeams = listOf(model.lineup.home!!, model.lineup.away!!)
        val allPlayers = persistedTeams.flatMap { it.players }
        assertThat(allPlayers.map { it.matchPlayerUid }).doesNotContainNull().doesNotContain("").doesNotHaveDuplicates()
        response.response.first().lineups.forEachIndexed { index, expected ->
            val stored = persistedTeams[index]
            val queried = queriedTeams[index]
            val expectedPlayers =
                expected.startXI.map { it.player to false } + expected.substitutes.map { it.player to true }
            assertThat(stored.teamApiSports!!.apiId).isEqualTo(expected.team.id)
            assertThat(stored.formation).isEqualTo(expected.formation)
            assertThat(queried.formation).isEqualTo(expected.formation)
            assertThat(stored.players).hasSize(expectedPlayers.size)
            assertThat(queried.players).hasSize(expected.startXI.size)
            assertThat(queried.substitutes).hasSize(expected.substitutes.size)
            for ((player, substitute) in expectedPlayers) {
                val saved = stored.players.single { it.name == player.name }
                assertThat(listOf(saved.number, saved.position, saved.grid, saved.substitute))
                    .isEqualTo(listOf(player.number, player.pos ?: "Unknown", player.grid, substitute))
                val actual =
                    (queried.players + queried.substitutes).single {
                        it.matchPlayerUid == saved.matchPlayerUid
                    }
                assertThat(actual.name).isEqualTo(saved.playerApiSports?.playerCore?.name ?: player.name)
                assertThat(listOf(actual.number, actual.position, actual.grid, actual.substitute))
                    .isEqualTo(listOf(player.number, player.pos ?: "Unknown", player.grid, substitute))
                assertThat(actual.playerUid).isEqualTo(saved.playerApiSports?.playerCore?.uid)
            }
        }
        return model
    }

    @Test
    @DisplayName("Fixture UID로 Match 데이터를 동기화하면 모든 엔티티가 정상 저장되어야 한다")
    fun `Fixture UID로 Match 데이터를 동기화하면 모든 엔티티가 정상 저장되어야 한다`() {
        log.info("=== 테스트 시작: 전체 Match 저장 흐름 ===")

        // when - FetcherProviderResolver를 통한 전체 흐름 실행
        log.info("Match 데이터 동기화 시작: UID = $testFixtureUid")
        val action = matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        log.info("Match 데이터 동기화 완료: action = $action")

        em.flush()
        em.clear()

        // then - 저장된 엔티티 검증
        log.info("=== 엔티티 검증 시작 ===")

        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)
        assertThat(fixture).isNotNull

        // 1. MatchTeam 검증
        log.info("[1/5] MatchTeam 검증...")
        verifyMatchTeams(fixture!!)

        // 2. MatchPlayer 검증
        log.info("[2/5] MatchPlayer 검증...")
        verifyMatchPlayers(fixture)

        // 3. MatchEvent 검증
        log.info("[3/5] MatchEvent 검증...")
        verifyMatchEvents(fixture)

        // 4. PlayerStats 검증
        log.info("[4/5] PlayerStats 검증...")
        verifyPlayerStats(fixture)

        // 5. TeamStats 검증
        log.info("[5/5] TeamStats 검증...")
        verifyTeamStats(fixture)

        log.info("=== 모든 엔티티 검증 완료 ===")
    }

    /**
     * #70: 경기 수집 경로(dispatcher → ApiSportsMatchSyncOrchestrator)는 경기 명단 정책(MATCH_LINEUP)으로
     * 팀 소속을 갱신해야 한다. 명단에 없는 기존 소속 선수는 남고, 출전 선수는 모두 소속으로 추가된다.
     */
    @Test
    @DisplayName("경기 수집은 경기 명단에 없는 기존 팀 소속 선수를 삭제하지 않고 출전 선수를 소속으로 추가해야 한다")
    fun `경기 수집은 경기 명단에 없는 기존 팀 소속 선수를 삭제하지 않고 출전 선수를 소속으로 추가해야 한다`() {
        // given - 홈 팀에 이번 경기 명단에 없는 소속 선수 1명
        val homeTeamCore = teamApiSportsRepository.findTeamApiSportsByApiIdWithTeamCore(HOME_TEAM_API_ID)!!.teamCore!!
        val benched =
            playerCoreRepository.save(
                PlayerCore(uid = uidGenerator.generateUid(), name = "Benched Squad Member", autoGenerated = true),
            )
        playerApiSportsRepository.save(
            PlayerApiSports(playerCore = benched, apiId = 990_000_001L, name = "Benched Squad Member"),
        )
        teamPlayerCoreRepository.save(TeamPlayerCore(team = homeTeamCore, player = benched))
        em.flush()
        em.clear()

        // when
        val result = matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        // then
        assertThat(result).isNotInstanceOf(MatchDataSyncResult.Error::class.java)

        val memberIds = teamPlayerCoreRepository.findByTeamId(homeTeamCore.id!!).mapNotNull { it.player?.id }
        assertThat(memberIds).contains(benched.id)

        val homeLineupApiIds =
            playerCollector
                .extractPlayersByTeam(mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID))
                .getValue(HOME_TEAM_API_ID)
                .mapNotNull { it.apiId }
                .distinct()
        assertThat(homeLineupApiIds).isNotEmpty
        val homeLineupCoreIds =
            playerApiSportsRepository.findAllByApiIdIn(homeLineupApiIds).mapNotNull {
                it.playerCore?.id
            }
        assertThat(homeLineupCoreIds).hasSize(homeLineupApiIds.size)
        assertThat(memberIds).containsAll(homeLineupCoreIds)
        assertThat(memberIds).hasSize(homeLineupCoreIds.size + 1)
    }

    @Test
    @DisplayName("반복 동기화 시 엔티티가 정상 업데이트되어야 한다")
    fun `반복 동기화 시 엔티티가 정상 업데이트되어야 한다`() {
        log.info("=== 테스트 시작: 반복 동기화 ===")

        // when - 첫 번째 동기화
        log.info("첫 번째 동기화 실행...")
        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        val firstSyncFixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)
        val firstMatchPlayerCount = firstSyncFixture?.homeTeam?.players?.size ?: 0
        val firstEventCount = firstSyncFixture?.events?.size ?: 0
        val firstHomeStats = requireNotNull(firstSyncFixture?.homeTeam?.teamStatistics)
        val firstAwayStats = requireNotNull(firstSyncFixture?.awayTeam?.teamStatistics)
        val firstStatIds = listOf(firstHomeStats.id, firstAwayStats.id)
        val originalHomeShots = firstHomeStats.totalShots
        firstHomeStats.totalShots = -1
        em.flush()
        em.clear()
        log.info("첫 번째 동기화 결과: MatchPlayer = $firstMatchPlayerCount, Events = $firstEventCount")

        // when - 두 번째 동기화 (업데이트)
        log.info("두 번째 동기화 실행...")
        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        val secondSyncFixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)
        val secondMatchPlayerCount = secondSyncFixture?.homeTeam?.players?.size ?: 0
        val secondEventCount = secondSyncFixture?.events?.size ?: 0
        log.info("두 번째 동기화 결과: MatchPlayer = $secondMatchPlayerCount, Events = $secondEventCount")

        // then - 데이터 일관성 유지
        assertThat(secondMatchPlayerCount).isEqualTo(firstMatchPlayerCount)
        assertThat(firstEventCount).isEqualTo(expectedEvents().size)
        assertThat(secondEventCount).isEqualTo(firstEventCount)
        assertEventsMatchResponse(requireNotNull(secondSyncFixture))
        assertThat(
            listOf(secondSyncFixture?.homeTeam?.teamStatistics?.id, secondSyncFixture?.awayTeam?.teamStatistics?.id),
        )
            .containsExactlyElementsOf(firstStatIds)
        assertThat(secondSyncFixture?.homeTeam?.teamStatistics?.totalShots).isEqualTo(originalHomeShots)
        verifyTeamStats(requireNotNull(secondSyncFixture))
        log.info("=== 반복 동기화 일관성 검증 완료 ===")
    }

    /**
     * provider 응답을 스냅샷으로 따르는 계약을 facade 요청 흐름 전체에서 검증합니다.
     * 로더의 fetch join으로 `fixture.events`가 초기화된 상태에서 삭제가 cascade로 취소되지 않아야 합니다.
     */
    @Test
    @DisplayName("두 번째 동기화 응답에서 중간 이벤트가 빠지면 DB 이벤트도 응답과 동일하게 맞춰진다")
    fun `응답에서 중간 이벤트가 빠지면 DB 이벤트도 응답과 동일해진다`() {
        // given: 실제 응답(이벤트 17개)으로 첫 동기화
        val original = mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID)
        val originalEvents = original.response.single().events
        assertThat(originalEvents).hasSize(17)

        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()
        val firstSync = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        assertThat(firstSync.events).hasSize(17)
        val firstPlayerCount = firstSync.homeTeam!!.players.size + firstSync.awayTeam!!.players.size
        em.clear()

        // when: 76' A. Diallo 골 하나가 빠진 응답으로 두 번째 동기화
        val removed = originalEvents.single { it.time.elapsed == 76 && it.type == "Goal" }
        val snapshotEvents = originalEvents.filterNot { it === removed }
        val modified = original.copy(response = listOf(original.response.single().copy(events = snapshotEvents)))
        doReturn(modified).whenever(mockFetcher).fetchFixtureSingle(TEST_FIXTURE_API_ID)

        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        // then: DB 이벤트가 응답 스냅샷과 동일해야 한다
        val secondSync = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        val savedEvents = secondSync.events.sortedBy { it.sequence }
        assertThat(savedEvents).hasSize(16)
        assertThat(savedEvents.map { it.sequence }).containsExactlyElementsOf(0 until 16)
        assertThat(savedEvents.none { it.elapsedTime == 76 && it.eventType == "Goal" }).isTrue()
        assertThat(savedEvents.map { listOf(it.elapsedTime, it.extraTime, it.eventType, it.detail) })
            .containsExactlyInAnyOrderElementsOf(
                snapshotEvents.map { listOf(it.time.elapsed, it.time.extra, it.type, it.detail) },
            )

        // 득점자는 라인업과 통계에 남아 있으므로 선수는 삭제되지 않아야 한다
        val secondPlayerCount = secondSync.homeTeam!!.players.size + secondSync.awayTeam!!.players.size
        assertThat(secondPlayerCount).isEqualTo(firstPlayerCount)
    }

    // ===== 검증 헬퍼 메서드들 =====

    private fun verifyMatchTeams(fixture: FixtureApiSports) {
        val homeTeam = fixture.homeTeam
        val awayTeam = fixture.awayTeam

        // Home Team 검증
        assertThat(homeTeam).isNotNull
        assertThat(homeTeam?.teamApiSports?.apiId).isEqualTo(HOME_TEAM_API_ID)
        assertThat(homeTeam?.formation).isNotNull
        assertThat(homeTeam?.playerColor).isNotNull
        assertThat(homeTeam?.goalkeeperColor).isNotNull
        assertThat(homeTeam?.winner).isTrue()
        log.info("  ✓ Home Team: ${homeTeam?.teamApiSports?.name}, Formation: ${homeTeam?.formation}")

        // Away Team 검증
        assertThat(awayTeam).isNotNull
        assertThat(awayTeam?.teamApiSports?.apiId).isEqualTo(AWAY_TEAM_API_ID)
        assertThat(awayTeam?.formation).isNotNull
        assertThat(awayTeam?.winner).isFalse()
        log.info("  ✓ Away Team: ${awayTeam?.teamApiSports?.name}, Formation: ${awayTeam?.formation}")
    }

    private fun verifyMatchPlayers(fixture: FixtureApiSports) {
        val homeTeam = fixture.homeTeam!!
        val awayTeam = fixture.awayTeam!!

        val homePlayers = homeTeam.players
        val awayPlayers = awayTeam.players

        // MatchPlayer 기본 검증
        assertThat(homePlayers).isNotEmpty
        assertThat(awayPlayers).isNotEmpty
        log.info("  ✓ Home Players: ${homePlayers.size}명")
        log.info("  ✓ Away Players: ${awayPlayers.size}명")

        // 선발/후보 구분 검증
        val homeStarters = homePlayers.filter { !it.substitute }
        val homeSubs = homePlayers.filter { it.substitute }
        assertThat(homeStarters).isNotEmpty
        assertThat(homeSubs).isNotEmpty
        log.info("  ✓ Home 선발: ${homeStarters.size}명, 후보: ${homeSubs.size}명")

        // 특정 선수 검증 (Lineup에서 확인 가능한 선수)
        val goalkeeper = homePlayers.find { it.name.contains("Bayındır") }
        assertThat(goalkeeper).isNotNull
        assertThat(goalkeeper?.position).isEqualTo("G")
        assertThat(goalkeeper?.substitute).isFalse()
        log.info("  ✓ 골키퍼 확인: ${goalkeeper?.name} (포지션: ${goalkeeper?.position}, 선발: ${!goalkeeper?.substitute!!})")

        // PlayerApiSports 연결 검증
        val playersWithApi = homePlayers.filter { it.playerApiSports != null }
        log.info("  ✓ PlayerApiSports 연결: ${playersWithApi.size}/${homePlayers.size}명")
    }

    private fun verifyMatchEvents(fixture: FixtureApiSports) {
        // 응답의 이벤트가 빠짐없이 저장되었는지 검증
        assertEventsMatchResponse(fixture)
        val events = fixture.events.sortedBy { it.sequence }
        log.info("  ✓ 총 이벤트: ${events.size}개, Sequence: 0 ~ ${events.last().sequence}")

        // Event 타입별 검증
        val goalEvents = events.filter { it.eventType == "Goal" }
        val substEvents = events.filter { it.eventType == "subst" }
        val cardEvents = events.filter { it.eventType == "Card" }

        log.info("  ✓ 골: ${goalEvents.size}개, 교체: ${substEvents.size}개, 카드: ${cardEvents.size}개")

        // 골 이벤트 상세 검증
        if (goalEvents.isNotEmpty()) {
            val firstGoal = goalEvents.first()
            assertThat(firstGoal.player).isNotNull
            assertThat(firstGoal.matchTeam).isNotNull
            log.info("  ✓ 첫 골: ${firstGoal.player?.name} (${firstGoal.elapsedTime}분, 타입: ${firstGoal.detail})")
        }

        // 교체 이벤트 검증: 저장 시 player = 들어온 선수(IN), assist = 나간 선수(OUT)로 정규화된다
        // 20' 원본은 player=Mazraoui(선발), assist=Dalot(후보)로 반대 순서이므로 정규화되어 뒤집혀야 한다
        val firstSubst = substEvents.single { it.elapsedTime == 20 }
        assertThat(firstSubst.player?.name).isEqualTo("Diogo Dalot")
        assertThat(firstSubst.assist?.name).isEqualTo("N. Mazraoui")
        log.info(
            "  ✓ 첫 교체: ${firstSubst.assist?.name} OUT → ${firstSubst.player?.name} IN (${firstSubst.elapsedTime}분)",
        )

        // 46' 원본은 player=Dalot, assist=Mainoo로 라인업 기준 둘 다 후보다.
        // 20'에 들어온 Dalot이 다시 나가는 연속 교체이므로 시뮬레이션된 필드 상태 기준으로 정규화되어야 한다
        val secondSubst = substEvents.single { it.elapsedTime == 46 }
        assertThat(secondSubst.player?.name).isEqualTo("K. Mainoo")
        assertThat(secondSubst.assist?.name).isEqualTo("Diogo Dalot")
        log.info(
            "  ✓ 연속 교체: ${secondSubst.assist?.name} OUT → ${secondSubst.player?.name} IN (${secondSubst.elapsedTime}분)",
        )
    }

    private fun verifyPlayerStats(fixture: FixtureApiSports) {
        val homeTeam = fixture.homeTeam!!
        val homePlayers = homeTeam.players
        val statsByPlayerUid = statsOfTeam(homeTeam).associateBy { it.matchPlayer!!.matchPlayerUid }

        // PlayerStats 존재 확인
        val playersWithStats = homePlayers.filter { it.matchPlayerUid in statsByPlayerUid }
        assertThat(playersWithStats).isNotEmpty
        log.info("  ✓ 통계 있는 선수: ${playersWithStats.size}/${homePlayers.size}명")

        // 특정 선수 통계 검증 (Bruno Fernandes - 주장)
        val brunoPlayer = homePlayers.find { it.name.contains("Bruno") || it.name.contains("Fernandes") }
        if (brunoPlayer != null) {
            val brunoStats = statsByPlayerUid[brunoPlayer.matchPlayerUid]
            assertThat(brunoStats).isNotNull
            assertThat(brunoStats?.isCaptain).isTrue()
            assertThat(brunoStats?.minutesPlayed).isNotNull
            log.info(
                "  ✓ Bruno Fernandes 통계: 출전 ${brunoStats?.minutesPlayed}분, 주장: ${brunoStats?.isCaptain}, 평점: ${brunoStats?.rating}",
            )
        }

        // 골키퍼 통계 검증
        val goalkeeperStats = playersWithStats.find { it.position == "G" }?.let { statsByPlayerUid[it.matchPlayerUid] }
        if (goalkeeperStats != null) {
            log.info("  ✓ 골키퍼 통계: 세이브 ${goalkeeperStats.saves}개, 실점 ${goalkeeperStats.goalsConceded}개")
        }

        // PlayerStats owning FK 검증
        playersWithStats.forEach { player ->
            assertThat(statsByPlayerUid[player.matchPlayerUid]?.matchPlayer).isEqualTo(player)
        }
        log.info("  ✓ PlayerStats → MatchPlayer 연관관계 정상")
    }

    /** mock 응답의 원본 이벤트 목록 (이벤트 17개) */
    private fun expectedEvents() = mockFetcher.fetchFixtureSingle(TEST_FIXTURE_API_ID).response.single().events

    /**
     * 저장된 이벤트가 mock 응답의 이벤트와 정확히 같은지 검증합니다.
     *
     * 이벤트는 저장 전에 시간 순으로 다시 정렬되므로 순서와 무관하게 `(시간, 추가시간, 타입, 상세)` 목록을 비교하고,
     * sequence는 0부터 빈틈없이 할당되었는지 따로 확인합니다.
     */
    private fun assertEventsMatchResponse(fixture: FixtureApiSports) {
        val expected = expectedEvents()
        val savedEvents = fixture.events.sortedBy { it.sequence }

        assertThat(savedEvents).hasSize(expected.size)
        assertThat(savedEvents.map { it.sequence }).containsExactlyElementsOf(0 until expected.size)
        assertThat(savedEvents.map { listOf(it.elapsedTime, it.extraTime, it.eventType, it.detail) })
            .containsExactlyInAnyOrderElementsOf(
                expected.map { listOf(it.time.elapsed, it.time.extra, it.type, it.detail) },
            )
    }

    private fun statsOfTeam(team: ApiSportsMatchTeam): List<ApiSportsMatchPlayerStatistics> =
        em.createQuery(
            "SELECT s FROM ApiSportsMatchPlayerStatistics s WHERE s.matchPlayer.matchTeam = :team",
            ApiSportsMatchPlayerStatistics::class.java,
        ).setParameter("team", team).resultList

    private fun verifyTeamStats(fixture: FixtureApiSports) {
        val homeTeam = fixture.homeTeam!!
        val awayTeam = fixture.awayTeam!!

        // TeamStats 존재 확인
        val homeStats = homeTeam.teamStatistics
        val awayStats = awayTeam.teamStatistics

        assertThat(homeStats).isNotNull
        assertThat(awayStats).isNotNull
        log.info("  ✓ Home/Away TeamStats 존재 확인")

        // Home TeamStats 상세 검증
        assertThat(homeStats?.ballPossession).isNotNull
        assertThat(homeStats?.totalShots).isNotNull
        assertThat(homeStats?.totalPasses).isNotNull
        log.info(
            "  ✓ Home Team 통계: 점유율 ${homeStats?.ballPossession}, 슈팅 ${homeStats?.totalShots}개, 패스 ${homeStats?.totalPasses}개",
        )

        // XG 리스트 검증
        val homeXgList = homeStats?.xgList
        assertThat(homeXgList).isNotEmpty
        val firstXg = homeXgList?.first()
        assertThat(firstXg?.expectedGoals).isGreaterThan(0.0)
        assertThat(firstXg?.elapsedTime).isEqualTo(90)
        log.info("  ✓ Home Team XG: ${firstXg?.expectedGoals} (elapsed: ${firstXg?.elapsedTime}분)")

        val awayXgList = awayStats?.xgList
        assertThat(awayXgList).isNotEmpty
        log.info(
            "  ✓ Away Team XG: ${awayXgList?.first()?.expectedGoals} (elapsed: ${awayXgList?.first()?.elapsedTime}분)",
        )

        // owning 방향의 MatchTeam → TeamStats 연결 검증
        assertThat(homeStats?.id).isNotNull
        assertThat(awayStats?.id).isNotNull
        assertThat(homeStats?.id).isNotEqualTo(awayStats?.id)
        log.info("  ✓ MatchTeam → TeamStats 연관관계 정상")
    }

    @Test
    @DisplayName("저장된 엔티티 간 연관관계가 모두 정상적으로 설정되어야 한다")
    fun `저장된 엔티티 간 연관관계가 모두 정상적으로 설정되어야 한다`() {
        log.info("=== 테스트 시작: 엔티티 연관관계 검증 ===")

        // given - Match 데이터 동기화
        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        // when - 엔티티 재조회
        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        val homeTeam = fixture.homeTeam!!
        val awayTeam = fixture.awayTeam!!

        // then - 연관관계 체인 검증
        log.info("[1/4] Fixture → MatchTeam 연관관계...")
        assertThat(fixture.homeTeam).isNotNull
        assertThat(fixture.awayTeam).isNotNull
        log.info("  ✓ Fixture → MatchTeam 연결 정상")

        log.info("[2/4] MatchTeam → MatchPlayer 연관관계...")
        assertThat(homeTeam.players).isNotEmpty
        homeTeam.players.forEach { player ->
            assertThat(player.matchTeam).isEqualTo(homeTeam)
        }
        log.info("  ✓ MatchTeam ↔ MatchPlayer 양방향 연결 정상 (${homeTeam.players.size}명)")

        log.info("[3/4] MatchPlayer → PlayerStats 연관관계...")
        val statsByPlayerUid = statsOfTeam(homeTeam).associateBy { it.matchPlayer!!.matchPlayerUid }
        val playersWithStats = homeTeam.players.filter { it.matchPlayerUid in statsByPlayerUid }
        playersWithStats.forEach { player ->
            assertThat(statsByPlayerUid[player.matchPlayerUid]?.matchPlayer).isEqualTo(player)
        }
        log.info("  ✓ PlayerStats → MatchPlayer 연결 정상 (${playersWithStats.size}명)")

        log.info("[4/4] MatchEvent → MatchPlayer 연관관계...")
        val eventsWithPlayer = fixture.events.filter { it.player != null }
        eventsWithPlayer.forEach { event ->
            val playerName = event.player?.name
            val foundInTeam =
                homeTeam.players.any { it.name == playerName } ||
                    awayTeam.players.any { it.name == playerName }
            assertThat(foundInTeam).isTrue()
        }
        log.info("  ✓ MatchEvent → MatchPlayer 연결 정상 (${eventsWithPlayer.size}개 이벤트)")

        log.info("=== 모든 연관관계 검증 완료 ===")
    }

    @Test
    @DisplayName("Player ID가 null인 선수도 MatchPlayer로 저장되어야 한다")
    fun `Player ID가 null인 선수도 MatchPlayer로 저장되어야 한다`() {
        log.info("=== 테스트 시작: ID=null 선수 처리 검증 ===")

        // when
        matchDataSyncDispatcher.syncByFixtureUid(testFixtureUid)
        em.flush()
        em.clear()

        // then
        val fixture = fixtureApiSportsRepository.findByApiId(TEST_FIXTURE_API_ID)!!
        val allPlayers = (fixture.homeTeam?.players ?: emptyList()) + (fixture.awayTeam?.players ?: emptyList())

        val playersWithoutApiId = allPlayers.filter { it.playerApiSports == null }
        log.info("  PlayerApiSports 없는 선수: ${playersWithoutApiId.size}명")

        // ID=null 선수도 이름이 있으면 저장되어야 함
        playersWithoutApiId.forEach { player ->
            assertThat(player.name).isNotBlank()
            assertThat(player.matchPlayerUid).isNotNull
            log.info(
                "    - ${player.name} (UID: ${player.matchPlayerUid}, 팀: ${player.matchTeam?.teamApiSports?.name})",
            )
        }

        log.info("=== ID=null 선수 처리 검증 완료 ===")
    }

    private inline fun flushAndClear() {
        em.flush()
        em.clear()
    }

    private fun providerFor(core: TeamCore?): TeamApiSports? =
        core?.let { teamApiSportsRepository.findTeamApiSportsInTeamCore(listOf(it)).singleOrNull() }
}
