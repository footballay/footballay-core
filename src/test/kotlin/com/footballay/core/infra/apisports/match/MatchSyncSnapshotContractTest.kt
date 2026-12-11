package com.footballay.core.infra.apisports.match

import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.module.kotlin.readValue
import com.footballay.core.MatchConfig
import com.footballay.core.MatchEntityGenerator
import com.footballay.core.TeamStatisticsConfig
import com.footballay.core.config.JacksonConfig
import com.footballay.core.infra.apisports.backbone.extractor.ApiSportsFixturePlayerCollector
import com.footballay.core.infra.apisports.backbone.sync.player.PlayerApiSportsSyncer
import com.footballay.core.infra.apisports.shared.fetch.impl.ApiSportsV3MockFetcher
import com.footballay.core.infra.dispatcher.match.MatchDataSyncResult
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchPlayer
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchTeam
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 경기 데이터 동기화가 API 응답 스냅샷을 DB에 어떻게 반영하는지에 대한 계약 테스트입니다.
 *
 * 운영의 [ApiSportsMatchSyncOrchestrator]와 같은 순서(PlayerApiSports 사전 동기화 -> facade)로 실행하고,
 * 테스트 트랜잭션을 쓰지 않습니다. 트랜잭션 경계가 운영과 같아야 rollback-only 상태와 커밋 실패가 드러나기 때문입니다.
 * 클래스 단위 `@Transactional` 테스트에서는 중간에 삼켜진 예외가 커밋 없이 롤백되어 보이지 않습니다.
 *
 * 응답 JSON은 mock fixture 1208397을 틀로 삼고 시나리오에 필요한 부분(팀, 라인업, 이벤트, 선수 통계)만 바꿉니다.
 * 독립된 H2 DB를 쓰도록 컨텍스트를 분리하고, 테스트마다 모든 테이블을 비웁니다.
 */
@SpringBootTest(
    properties = [
        "footballay.test.redis.enabled=false",
        "spring.quartz.auto-startup=false",
        "footballay.test.isolated-context=match-sync-snapshot-contract",
    ],
)
@ActiveProfiles("test")
@Import(MatchEntityGenerator::class)
class MatchSyncSnapshotContractTest {
    @Autowired private lateinit var facade: ApiSportsMatchEntitySyncFacade

    @Autowired private lateinit var playerCollector: ApiSportsFixturePlayerCollector

    @Autowired private lateinit var playerApiSportsSyncer: PlayerApiSportsSyncer

    @Autowired private lateinit var entityGenerator: MatchEntityGenerator

    @Autowired private lateinit var em: EntityManager

    @Autowired private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    private val objectMapper = JacksonConfig().objectMapper()

    private val template: ObjectNode =
        objectMapper.valueToTree(ApiSportsV3MockFetcher(objectMapper).fetchFixtureSingle(TEMPLATE_FIXTURE_ID))

    @BeforeEach
    fun setUp() {
        // 생성기는 하나의 트랜잭션 안에서 엔티티를 이어 저장한다고 가정하므로 트랜잭션으로 감싼다
        TransactionTemplate(transactionManager).executeWithoutResult {
            entityGenerator.createBasicMatchEntities(
                MatchConfig(
                    fixtureApiId = FIXTURE_API_ID,
                    homeTeamApiId = HOME,
                    awayTeamApiId = AWAY,
                    playerConfigs = emptyList(),
                    // 운영처럼 팀 통계는 동기화가 만들도록 생성기에서는 만들지 않는다
                    homeTeamStats = TeamStatisticsConfig(createStatistics = false),
                    awayTeamStats = TeamStatisticsConfig(createStatistics = false),
                ),
            )
        }
    }

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.execute("SET REFERENTIAL_INTEGRITY FALSE")
        jdbcTemplate
            .queryForList(
                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_TYPE = 'BASE TABLE'",
                String::class.java,
            ).forEach { jdbcTemplate.execute("TRUNCATE TABLE \"$it\"") }
        jdbcTemplate.execute("SET REFERENTIAL_INTEGRITY TRUE")
    }

    // ---------------------------------------------------------------------
    // 정상 동기화
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("첫 동기화는 스냅샷의 선수, 이벤트, 선수 통계, 팀 통계를 그대로 저장하고 선수를 PlayerApiSports와 팀에 연결한다")
    fun firstSyncStoresSnapshot() {
        // when
        val result = sync(baseSnapshot())

        // then
        assertThat(result).isNotInstanceOf(MatchDataSyncResult.Error::class.java)
        val state = dbState()

        assertThat(
            state.players.map {
                PlayerSummary(it.name, it.apiId, it.teamApiId, it.number, it.position, it.substitute)
            },
        )
            .containsExactlyInAnyOrder(
                PlayerSummary("Home Keeper", 101, HOME, 1, "G", false),
                PlayerSummary("Home Striker", 102, HOME, 9, "F", false),
                PlayerSummary("Home Sub", 103, HOME, 14, "M", true),
                PlayerSummary("Away Keeper", 201, AWAY, 1, "G", false),
                PlayerSummary("Away Midfielder", 202, AWAY, 8, "M", false),
                PlayerSummary("Away Sub", 203, AWAY, 20, "F", true),
                PlayerSummary("Away Sub Two", 204, AWAY, 21, "D", true),
            )

        assertThat(state.events.map { it.sequence }).containsExactly(0, 1, 2)
        val goal = state.events[0]
        assertThat(goal.type).isEqualTo("Goal")
        assertThat(goal.playerUid).isEqualTo(state.uidOf(102))
        assertThat(goal.assistUid).isEqualTo(state.uidOf(101))
        val card = state.events[1]
        assertThat(card.type).isEqualTo("Card")
        assertThat(card.playerUid).isEqualTo(state.uidOf(202))
        assertThat(card.assistUid).isNull()
        val subst = state.events[2]
        assertThat(subst.type).isEqualTo("subst")
        assertThat(
            setOf(subst.playerUid, subst.assistUid),
        ).containsExactlyInAnyOrder(state.uidOf(102), state.uidOf(103))

        // 선수 통계는 선수마다 하나씩, 자기 선수에 연결된다 (통계의 등번호와 포지션으로 확인)
        assertThat(state.stats).containsExactlyInAnyOrderElementsOf(
            state.players.map {
                StatRow(it.uid, it.number, it.position)
            },
        )
        assertThat(state.teamStats).containsExactlyInAnyOrder(HOME to "55%", AWAY to templateAwayBallPossession())
    }

    @Test
    @DisplayName("같은 스냅샷을 다시 동기화하면 DB 상태가 바뀌지 않는다: 선수 uid, 이벤트 id, 이벤트-선수 연결, 통계 연결이 모두 유지된다")
    fun resyncOfSameSnapshotIsIdempotent() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when
        val result = sync(baseSnapshot())

        // then
        assertSuccess(result)
        assertThat(dbState()).isEqualTo(before)
    }

    @Test
    @DisplayName("선수 정보(등번호, 포지션)가 바뀌면 같은 MatchPlayer 행을 갱신하고 uid는 유지한다")
    fun playerAttributeChangeUpdatesSameRow() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when
        val changed =
            baseSnapshot().copy(
                home = baseSnapshot().home.map { if (it.id == 102L) it.copy(number = 99) else it },
                away = baseSnapshot().away.map { if (it.id == 203L) it.copy(pos = "M", statPosition = "M") else it },
            )
        assertSuccess(sync(changed))

        // then
        val after = dbState()
        assertThat(after.players.map { it.uid }).containsExactlyInAnyOrderElementsOf(before.players.map { it.uid })
        assertThat(after.player(102).number).isEqualTo(99)
        assertThat(after.player(203).position).isEqualTo("M")
        assertThat(after.stats).contains(StatRow(before.uidOf(102), 99, "F"), StatRow(before.uidOf(203), 20, "M"))
        assertThat(after.stats).hasSameSizeAs(before.stats)
        assertThat(after.events).isEqualTo(before.events)
    }

    @Test
    @DisplayName("이벤트가 추가되면 기존 이벤트 행(id)은 유지되고 새 이벤트만 추가된다")
    fun addedEventIsAppended() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when
        val withNewGoal =
            baseSnapshot().copy(
                events =
                    baseSnapshot().events +
                        SnapEvent(AWAY, 203, "Away Sub", type = "Goal", detail = "Normal Goal", elapsed = 75),
            )
        assertSuccess(sync(withNewGoal))

        // then
        val after = dbState()
        assertThat(after.events.take(3)).isEqualTo(before.events)
        assertThat(after.events).hasSize(4)
        assertThat(after.events[3].sequence).isEqualTo(3)
        assertThat(after.events[3].playerUid).isEqualTo(before.uidOf(203))
        assertThat(after.players).isEqualTo(before.players)
    }

    @Test
    @DisplayName("마지막 이벤트가 스냅샷에서 사라지면 그 이벤트만 삭제되고 선수는 삭제되지 않는다")
    fun removedLastEventIsDeleted() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when
        assertSuccess(sync(baseSnapshot().copy(events = baseSnapshot().events.dropLast(1))))

        // then
        val after = dbState()
        assertThat(after.events).isEqualTo(before.events.take(2))
        assertThat(after.players).isEqualTo(before.players)
    }

    @Test
    @DisplayName("이벤트의 선수가 다른 기존 선수로 바뀌면 같은 이벤트 행(id)의 선수 연결만 바뀐다")
    fun eventPlayerChangeRepointsSameRow() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when: 1번 이벤트(카드)의 대상이 Away Midfielder(202)에서 Away Keeper(201)로 정정됨
        val corrected =
            baseSnapshot().copy(
                events =
                    baseSnapshot().events.mapIndexed { i, e ->
                        if (i ==
                            1
                        ) {
                            e.copy(playerId = 201, playerName = "Away Keeper")
                        } else {
                            e
                        }
                    },
            )
        assertSuccess(sync(corrected))

        // then
        val after = dbState()
        assertThat(after.events[1].id).isEqualTo(before.events[1].id)
        assertThat(after.events[1].playerUid).isEqualTo(before.uidOf(201))
        assertThat(after.events[0]).isEqualTo(before.events[0])
        assertThat(after.events[2]).isEqualTo(before.events[2])
        assertThat(after.players).isEqualTo(before.players)
    }

    @Test
    @DisplayName("이벤트가 참조하지 않는 선수가 스냅샷에서 사라지면 그 선수와 선수 통계만 삭제되고 나머지는 유지된다")
    fun removedPlayerWithoutEventIsDeleted() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()
        val removedUid = before.uidOf(203)

        // when: Away Sub(203)이 응답에서 사라짐. 원정 후보가 비면 이벤트 처리가 생략되므로 Away Sub Two(204)는 남긴다
        assertSuccess(sync(baseSnapshot().copy(away = baseSnapshot().away.filterNot { it.id == 203L })))

        // then
        val after = dbState()
        assertThat(after.players).isEqualTo(before.players.filterNot { it.uid == removedUid })
        assertThat(after.stats).isEqualTo(before.stats.filterNot { it.playerUid == removedUid })
        assertThat(after.events).isEqualTo(before.events)
    }

    @Test
    @DisplayName("id 없는 선수(라인업 null, 통계 0)는 매 동기화마다 같은 행으로 유지되고 새로 생기거나 삭제되지 않는다")
    fun idlessPlayerStaysStable() {
        // given: 1557439 Callum 사례처럼 라인업에는 id가 null, 통계에는 0으로 오는 선수
        val snapshot =
            baseSnapshot().copy(
                home =
                    baseSnapshot().home +
                        SnapPlayer(
                            id = null,
                            name = "Idless Youth",
                            number = 70,
                            pos = "M",
                            starter = false,
                            statId = 0,
                        ),
            )

        // when
        assertSuccess(sync(snapshot))
        val first = dbState()
        assertSuccess(sync(snapshot))

        // then
        assertThat(dbState()).isEqualTo(first)
        val idless = first.players.filter { it.name == "Idless Youth" }
        assertThat(idless).hasSize(1)
        assertThat(idless.single().apiId).isNull()
        assertThat(first.stats).contains(StatRow(idless.single().uid, 70, "M"))
    }

    @Test
    @DisplayName("양 팀에 이름이 같은 선수가 있어도 각자 자기 PlayerApiSports와 팀에 연결되고, 다시 동기화해도 유지된다")
    fun sameNamePlayersInBothTeamsStayStable() {
        // given: 1507026 Italo 사례
        val snapshot =
            baseSnapshot().copy(
                home =
                    baseSnapshot().home +
                        SnapPlayer(id = 301229, name = "Italo", number = 5, pos = "M", starter = false),
                away =
                    baseSnapshot().away +
                        SnapPlayer(id = 410229, name = "Italo", number = 95, pos = "F", starter = false),
            )

        // when
        assertSuccess(sync(snapshot))
        val first = dbState()
        assertSuccess(sync(snapshot))

        // then
        assertThat(dbState()).isEqualTo(first)
        assertThat(first.player(301229).teamApiId).isEqualTo(HOME)
        assertThat(first.player(301229).number).isEqualTo(5)
        assertThat(first.player(410229).teamApiId).isEqualTo(AWAY)
        assertThat(first.player(410229).number).isEqualTo(95)
    }

    // ---------------------------------------------------------------------
    // 이벤트가 참조하던 선수의 삭제
    // 선수는 선수 단계에서, 이벤트는 그 다음 이벤트 단계에서 정리된다. 선수를 지울 때 이벤트가 아직 그 선수를 가리키고 있어도
    // 동기화가 실패하면 안 된다.
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("선수와 그 선수를 참조하던 이벤트가 함께 스냅샷에서 사라지면 둘 다 삭제되고 나머지는 유지된다")
    fun removedPlayerWithRemovedEventIsDeleted() {
        // given: Away Sub(203)의 카드가 마지막 이벤트로 있음
        val withCard =
            baseSnapshot().copy(
                events =
                    baseSnapshot().events +
                        SnapEvent(AWAY, 203, "Away Sub", type = "Card", detail = "Yellow Card", elapsed = 70),
            )
        assertSuccess(sync(withCard))
        val before = dbState()
        val removedUid = before.uidOf(203)
        assertThat(before.events[3].playerUid).isEqualTo(removedUid)

        // when: 203과 그 카드가 함께 사라짐 (카드 취소 후 선수 정보 정정 등)
        val result = sync(baseSnapshot().copy(away = baseSnapshot().away.filterNot { it.id == 203L }))

        // then
        assertSuccess(result)
        val after = dbState()
        assertThat(after.players).isEqualTo(before.players.filterNot { it.uid == removedUid })
        assertThat(after.stats).isEqualTo(before.stats.filterNot { it.playerUid == removedUid })
        assertThat(after.events).isEqualTo(before.events.take(3))
    }

    @Test
    @DisplayName("유지되는 이벤트의 선수가 새 선수로 바뀌고 기존 선수가 사라지면, 같은 이벤트 행이 새 선수를 가리키고 기존 선수는 삭제된다")
    fun retainedEventMovesToNewPlayerWhenOldPlayerIsRemoved() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()
        val replacedUid = before.uidOf(202)

        // when: Away Midfielder(202)가 응답에서 Away Replacement(205)로 바뀌고, 1번 이벤트(카드)도 205를 가리킴
        val replaced =
            baseSnapshot().copy(
                away =
                    baseSnapshot().away.map {
                        if (it.id ==
                            202L
                        ) {
                            SnapPlayer(id = 205, name = "Away Replacement", number = 18, pos = "M", starter = true)
                        } else {
                            it
                        }
                    },
                events =
                    baseSnapshot().events.mapIndexed { i, e ->
                        if (i == 1) e.copy(playerId = 205, playerName = "Away Replacement") else e
                    },
            )
        val result = sync(replaced)

        // then
        assertSuccess(result)
        val after = dbState()
        val newPlayer = after.player(205)
        assertThat(newPlayer.name).isEqualTo("Away Replacement")
        assertThat(newPlayer.teamApiId).isEqualTo(AWAY)
        assertThat(after.players.map { it.uid }).doesNotContain(replacedUid)
        assertThat(after.players.filterNot { it.uid == newPlayer.uid }).isEqualTo(
            before.players.filterNot {
                it.uid ==
                    replacedUid
            },
        )
        assertThat(after.stats.map { it.playerUid }).doesNotContain(replacedUid).contains(newPlayer.uid)

        assertThat(after.events[1].id).isEqualTo(before.events[1].id)
        assertThat(after.events[1].playerUid).isEqualTo(newPlayer.uid)
        assertThat(after.events[0]).isEqualTo(before.events[0])
        assertThat(after.events[2]).isEqualTo(before.events[2])
    }

    @Test
    @DisplayName("이벤트가 스냅샷에 없는 오래된 중복 선수 행을 가리키면, 그 행은 삭제되고 같은 이벤트 행이 스냅샷의 선수를 가리킨다")
    fun eventPointingToStaleDuplicateIsRepointed() {
        // given: 이전 버그로 남은 중복 행처럼, PlayerApiSports 연결 없이 같은 이름의 'Away Midfielder' 행이 있고 카드가 그 행을 가리킴
        assertSuccess(sync(baseSnapshot()))
        val clean = dbState()
        insertStaleDuplicateReferencedByEvent(name = "Away Midfielder", eventSequence = 1)
        val corrupted = dbState()
        assertThat(corrupted.players).hasSize(clean.players.size + 1)
        assertThat(corrupted.events[1].playerUid).isEqualTo(STALE_UID)

        // when
        val result = sync(baseSnapshot())

        // then: 중복 행이 정리되고 DB가 깨끗한 상태와 같아진다
        assertSuccess(result)
        assertThat(dbState()).isEqualTo(clean)
    }

    /** 원정팀에 PlayerApiSports 연결이 없는 선수 행을 만들고, 주어진 순서의 이벤트가 그 행을 가리키게 한다. */
    private fun insertStaleDuplicateReferencedByEvent(
        name: String,
        eventSequence: Int,
    ) {
        TransactionTemplate(transactionManager).executeWithoutResult {
            val awayTeam =
                em
                    .createQuery(
                        "SELECT mt FROM ApiSportsMatchTeam mt JOIN mt.teamApiSports tas WHERE tas.apiId = :apiId",
                        ApiSportsMatchTeam::class.java,
                    ).setParameter("apiId", AWAY)
                    .singleResult
            val stale =
                ApiSportsMatchPlayer(
                    matchPlayerUid = STALE_UID,
                    name = name,
                    position = "M",
                    substitute = false,
                    matchTeam = awayTeam,
                )
            em.persist(stale)
            val updated =
                em
                    .createQuery("UPDATE ApiSportsMatchEvent e SET e.player = :player WHERE e.sequence = :sequence")
                    .setParameter("player", stale)
                    .setParameter("sequence", eventSequence)
                    .executeUpdate()
            check(updated == 1) { "expected one event at sequence $eventSequence, updated $updated" }
        }
    }

    // ---------------------------------------------------------------------
    // 실패 시 계약: 한 단계라도 DB 오류가 나면 그 동기화 전체가 반영되지 않고 Error를 반환한다
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("이벤트 저장 단계에서 DB 오류가 나면 Error를 반환하고 그 동기화의 변경은 하나도 반영되지 않으며, 다음 정상 동기화는 성공한다")
    fun eventStepFailureRollsBackWholeSync() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when: 새 선수와, 컬럼 길이를 넘는 comments를 가진 새 이벤트가 함께 들어옴
        val broken =
            baseSnapshot().copy(
                away =
                    baseSnapshot().away +
                        SnapPlayer(id = 205, name = "Away Late Sub", number = 30, pos = "F", starter = false),
                events =
                    baseSnapshot().events +
                        SnapEvent(
                            AWAY,
                            205,
                            "Away Late Sub",
                            type = "Card",
                            detail = "Yellow Card",
                            elapsed = 80,
                            comments = TOO_LONG,
                        ),
            )
        val result = sync(broken)

        // then
        assertErrorCarriesDbCause(result)
        assertThat(dbState()).isEqualTo(before)

        assertSuccess(sync(baseSnapshot()))
        assertThat(dbState()).isEqualTo(before)
    }

    @Test
    @DisplayName("선수 통계 저장 단계에서 DB 오류가 나면 Error를 반환하고 그 동기화의 변경은 하나도 반영되지 않으며, 다음 정상 동기화는 성공한다")
    fun playerStatStepFailureRollsBackWholeSync() {
        // given
        assertSuccess(sync(baseSnapshot()))
        val before = dbState()

        // when: 새 선수의 통계 position이 컬럼 길이를 넘음 (라인업 position은 정상)
        val broken =
            baseSnapshot().copy(
                away =
                    baseSnapshot().away +
                        SnapPlayer(
                            id = 205,
                            name = "Away Late Sub",
                            number = 30,
                            pos = "F",
                            starter = false,
                            statPosition = TOO_LONG,
                        ),
            )
        val result = sync(broken)

        // then
        assertErrorCarriesDbCause(result)
        assertThat(dbState()).isEqualTo(before)

        assertSuccess(sync(baseSnapshot()))
        assertThat(dbState()).isEqualTo(before)
    }

    @Test
    @DisplayName("팀 통계 저장 단계에서 DB 오류가 나면 Error를 반환하고 선수, 이벤트를 포함해 아무것도 저장되지 않으며, 다음 정상 동기화는 성공한다")
    fun teamStatStepFailureRollsBackWholeSync() {
        // when: 첫 동기화에서 팀 통계 값이 컬럼 길이를 넘음
        val result = sync(baseSnapshot().copy(homeBallPossession = TOO_LONG))

        // then
        assertErrorCarriesDbCause(result)
        val state = dbState()
        assertThat(state.players).isEmpty()
        assertThat(state.events).isEmpty()
        assertThat(state.stats).isEmpty()
        assertThat(state.teamStats).isEmpty()

        assertSuccess(sync(baseSnapshot()))
        assertThat(dbState().players).hasSize(7)
    }

    // ---------------------------------------------------------------------
    // 시나리오
    // ---------------------------------------------------------------------

    private data class SnapPlayer(
        val id: Long?,
        val name: String,
        val number: Int,
        val pos: String,
        val starter: Boolean,
        val statId: Long? = id,
        val statPosition: String = pos,
    )

    private data class SnapEvent(
        val teamId: Long,
        val playerId: Long?,
        val playerName: String?,
        val assistId: Long? = null,
        val assistName: String? = null,
        val type: String,
        val detail: String,
        val elapsed: Int,
        val comments: String? = null,
    )

    private data class Snapshot(
        val home: List<SnapPlayer>,
        val away: List<SnapPlayer>,
        val events: List<SnapEvent>,
        val homeBallPossession: String = "55%",
    )

    /** 양 팀 모두 선발과 후보가 있어야 이벤트가 처리된다(MatchEventExtractorImpl.validateLineupInfo). */
    private fun baseSnapshot() =
        Snapshot(
            home =
                listOf(
                    SnapPlayer(101, "Home Keeper", 1, "G", starter = true),
                    SnapPlayer(102, "Home Striker", 9, "F", starter = true),
                    SnapPlayer(103, "Home Sub", 14, "M", starter = false),
                ),
            away =
                listOf(
                    SnapPlayer(201, "Away Keeper", 1, "G", starter = true),
                    SnapPlayer(202, "Away Midfielder", 8, "M", starter = true),
                    SnapPlayer(203, "Away Sub", 20, "F", starter = false),
                    SnapPlayer(204, "Away Sub Two", 21, "D", starter = false),
                ),
            events =
                listOf(
                    SnapEvent(
                        HOME,
                        102,
                        "Home Striker",
                        101,
                        "Home Keeper",
                        type = "Goal",
                        detail = "Normal Goal",
                        elapsed = 10,
                    ),
                    SnapEvent(AWAY, 202, "Away Midfielder", type = "Card", detail = "Yellow Card", elapsed = 20),
                    SnapEvent(
                        HOME,
                        102,
                        "Home Striker",
                        103,
                        "Home Sub",
                        type = "subst",
                        detail = "Substitution 1",
                        elapsed = 60,
                    ),
                ),
        )

    // ---------------------------------------------------------------------
    // 실행: 운영 orchestrator와 같은 순서
    // ---------------------------------------------------------------------

    private fun sync(snapshot: Snapshot): MatchDataSyncResult {
        val response = objectMapper.readValue<ApiSportsFixtureSingle>(toResponseJson(snapshot).toString())
        playerCollector.extractPlayersByTeam(response).forEach { (teamId, dtos) ->
            playerApiSportsSyncer.syncPlayersOfTeamByLineup(teamId, dtos)
        }
        return facade.syncFixtureMatchEntities(FullMatchSyncDto.of(response))
    }

    /** 실패 결과가 커밋 시점의 UnexpectedRollbackException이 아니라 실제 DB 오류를 담고 있는지 확인한다. */
    private fun assertErrorCarriesDbCause(result: MatchDataSyncResult) {
        assertThat(result).isInstanceOf(MatchDataSyncResult.Error::class.java)
        assertThat((result as MatchDataSyncResult.Error).message)
            .contains("could not execute statement")
            .doesNotContain("rollback-only")
    }

    private fun assertSuccess(result: MatchDataSyncResult) {
        assertThat(result).describedAs("sync result: %s", result).isNotInstanceOf(MatchDataSyncResult.Error::class.java)
    }

    private fun toResponseJson(snapshot: Snapshot): ObjectNode {
        val root = template.deepCopy()
        val fixtureResponse = root["response"][0] as ObjectNode

        (fixtureResponse["fixture"] as ObjectNode).apply {
            put("id", FIXTURE_API_ID)
            put("date", Instant.now().minus(1, ChronoUnit.HOURS).toString())
            (get("status") as ObjectNode).apply {
                put("long", "Second Half")
                put("short", "2H")
                put("elapsed", 60)
                putNull("extra")
            }
        }
        (fixtureResponse["teams"] as ObjectNode).apply {
            (get("home") as ObjectNode).put("id", HOME)
            (get("away") as ObjectNode).put("id", AWAY)
        }

        fixtureResponse.set<ArrayNode>(
            "events",
            objectMapper.createArrayNode().addAll(
                snapshot.events.map {
                    eventNode(it)
                },
            ),
        )
        fixtureResponse.set<ArrayNode>(
            "lineups",
            objectMapper.createArrayNode().add(lineupNode(HOME, snapshot.home)).add(lineupNode(AWAY, snapshot.away)),
        )
        fixtureResponse.set<ArrayNode>(
            "players",
            objectMapper.createArrayNode().add(
                teamPlayersNode(HOME, snapshot.home),
            ).add(teamPlayersNode(AWAY, snapshot.away)),
        )

        val teamStatistics = fixtureResponse["statistics"] as ArrayNode
        ((teamStatistics[0] as ObjectNode)["team"] as ObjectNode).put("id", HOME)
        ((teamStatistics[1] as ObjectNode)["team"] as ObjectNode).put("id", AWAY)
        (teamStatistics[0]["statistics"] as ArrayNode)
            .map { it as ObjectNode }
            .single { it["type"].asText() == "Ball Possession" }
            .put("value", snapshot.homeBallPossession)

        return root
    }

    private fun eventNode(event: SnapEvent): ObjectNode =
        objectMapper.createObjectNode().apply {
            putObject("time").put("elapsed", event.elapsed).putNull("extra")
            putObject("team").put("id", event.teamId).put("name", teamName(event.teamId)).put("logo", "")
            putObject("player").putIdOrNull("id", event.playerId).put("name", event.playerName)
            putObject("assist").putIdOrNull("id", event.assistId).put("name", event.assistName)
            put("type", event.type)
            put("detail", event.detail)
            put("comments", event.comments)
        }

    private fun lineupNode(
        teamId: Long,
        players: List<SnapPlayer>,
    ): ObjectNode {
        val lineup = (template["response"][0]["lineups"][0] as ObjectNode).deepCopy()
        (lineup["team"] as ObjectNode).put("id", teamId).put("name", teamName(teamId))
        lineup.set<ArrayNode>(
            "startXI",
            objectMapper.createArrayNode().addAll(
                players.filter {
                    it.starter
                }.map { lineupPlayerNode(it, "1:1") },
            ),
        )
        lineup.set<ArrayNode>(
            "substitutes",
            objectMapper.createArrayNode().addAll(
                players.filterNot {
                    it.starter
                }.map { lineupPlayerNode(it, null) },
            ),
        )
        return lineup
    }

    private fun lineupPlayerNode(
        player: SnapPlayer,
        grid: String?,
    ): ObjectNode =
        objectMapper.createObjectNode().apply {
            putObject("player")
                .putIdOrNull("id", player.id)
                .put("name", player.name)
                .put("number", player.number)
                .put("pos", player.pos)
                .put("grid", grid)
        }

    private fun teamPlayersNode(
        teamId: Long,
        players: List<SnapPlayer>,
    ): ObjectNode {
        val teamPlayers = (template["response"][0]["players"][0] as ObjectNode).deepCopy()
        (teamPlayers["team"] as ObjectNode).put("id", teamId).put("name", teamName(teamId))
        val statTemplate = template["response"][0]["players"][0]["players"][0] as ObjectNode
        val nodes =
            players.map { player ->
                statTemplate.deepCopy().apply {
                    (get("player") as ObjectNode).putIdOrNull("id", player.statId).put("name", player.name)
                    val games = get("statistics")[0]["games"] as ObjectNode
                    games.put("number", player.number)
                    games.put("position", player.statPosition)
                    games.put("substitute", !player.starter)
                }
            }
        teamPlayers.set<ArrayNode>("players", objectMapper.createArrayNode().addAll(nodes))
        return teamPlayers
    }

    private fun ObjectNode.putIdOrNull(
        field: String,
        id: Long?,
    ): ObjectNode = if (id == null) putNull(field) else put(field, id)

    private fun templateAwayBallPossession(): String =
        template["response"][0]["statistics"][1]["statistics"]
            .single { it["type"].asText() == "Ball Possession" }["value"]
            .asText()

    private fun teamName(teamId: Long) = if (teamId == HOME) "Home FC" else "Away FC"

    // ---------------------------------------------------------------------
    // DB 상태 조회
    // ---------------------------------------------------------------------

    private data class PlayerSummary(
        val name: String,
        val apiId: Long?,
        val teamApiId: Long?,
        val number: Int?,
        val position: String,
        val substitute: Boolean,
    )

    private data class PlayerRow(
        val uid: String,
        val name: String,
        val number: Int?,
        val position: String,
        val substitute: Boolean,
        val apiId: Long?,
        val teamApiId: Long?,
    )

    private data class EventRow(
        val id: Long,
        val sequence: Int,
        val type: String?,
        val detail: String?,
        val elapsed: Int?,
        val comments: String?,
        val playerUid: String?,
        val assistUid: String?,
    )

    private data class StatRow(
        val playerUid: String?,
        val shirtNumber: Int?,
        val position: String?,
    )

    private data class DbState(
        val players: List<PlayerRow>,
        val events: List<EventRow>,
        val stats: List<StatRow>,
        val teamStats: List<Pair<Long?, String?>>,
    ) {
        fun player(apiId: Long): PlayerRow = players.single { it.apiId == apiId }

        fun uidOf(apiId: Long): String = player(apiId).uid
    }

    @Suppress("UNCHECKED_CAST")
    private fun rows(jpql: String): List<Array<Any?>> = em.createQuery(jpql).resultList as List<Array<Any?>>

    private fun dbState(): DbState {
        em.clear()
        val players =
            rows(
                "SELECT p.matchPlayerUid, p.name, p.number, p.position, p.substitute, pas.apiId, tas.apiId " +
                    "FROM ApiSportsMatchPlayer p LEFT JOIN p.playerApiSports pas LEFT JOIN p.matchTeam mt LEFT JOIN mt.teamApiSports tas",
            ).map {
                PlayerRow(
                    it[0] as String,
                    it[1] as String,
                    it[2] as Int?,
                    it[3] as String,
                    it[4] as Boolean,
                    it[5] as Long?,
                    it[6] as Long?,
                )
            }
                .sortedBy { it.uid }
        val events =
            rows(
                "SELECT e.id, e.sequence, e.eventType, e.detail, e.elapsedTime, e.comments, " +
                    "pl.matchPlayerUid, a.matchPlayerUid " +
                    "FROM ApiSportsMatchEvent e LEFT JOIN e.player pl LEFT JOIN e.assist a",
            ).map {
                EventRow(
                    it[0] as Long,
                    it[1] as Int,
                    it[2] as String?,
                    it[3] as String?,
                    it[4] as Int?,
                    it[5] as String?,
                    it[6] as String?,
                    it[7] as String?,
                )
            }.sortedBy { it.sequence }
        val stats =
            rows(
                "SELECT mp.matchPlayerUid, s.shirtNumber, s.position " +
                    "FROM ApiSportsMatchPlayerStatistics s LEFT JOIN s.matchPlayer mp",
            ).map { StatRow(it[0] as String?, it[1] as Int?, it[2] as String?) }
                .sortedWith(compareBy({ it.playerUid }, { it.shirtNumber }))
        val teamStats =
            rows(
                "SELECT tas.apiId, ts.ballPossession " +
                    "FROM ApiSportsMatchTeam mt JOIN mt.teamStatistics ts LEFT JOIN mt.teamApiSports tas",
            ).map { (it[0] as Long?) to (it[1] as String?) }
                .sortedBy { it.first }
        return DbState(players, events, stats, teamStats)
    }

    companion object {
        private const val TEMPLATE_FIXTURE_ID = 1208397L
        private const val FIXTURE_API_ID = 9_900_001L
        private const val HOME = 33L
        private const val AWAY = 42L
        private val TOO_LONG = "x".repeat(300)
        private const val STALE_UID = "stale00duplicate"
    }
}
