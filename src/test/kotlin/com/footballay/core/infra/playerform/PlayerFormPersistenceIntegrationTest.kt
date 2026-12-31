package com.footballay.core.infra.playerform

import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormChanges
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.rule.BrokenTeamStatsRule
import com.footballay.core.domain.playerform.rule.MissingRatingsRule
import com.footballay.core.domain.playerform.rule.ProvisionalMatchRule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.transaction.TestTransaction
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.sql.DriverManager
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** 실제 PostgreSQL 에 V20 migration 을 적용하고 원본 읽기, 바뀐 행만 저장, 조회를 검증합니다. 엔티티와 migration 이 어긋나면 컨텍스트가 뜨지 않습니다(validate). */
@Testcontainers
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    JdbcPlayerFormStore::class,
    ApiSportsFormSourceAdapter::class,
    FixtureContextAdapter::class,
    SquadAdapter::class,
    CoreNameLookupAdapter::class,
)
class PlayerFormPersistenceIntegrationTest {
    @Autowired lateinit var jdbc: JdbcTemplate

    @Autowired lateinit var store: JdbcPlayerFormStore

    @Autowired lateinit var source: ApiSportsFormSourceAdapter

    @Autowired lateinit var squads: SquadAdapter

    @Autowired lateinit var names: CoreNameLookupAdapter

    @Autowired lateinit var fixtureContext: FixtureContextAdapter

    private val now = Instant.parse("2026-10-20T00:00:00Z")
    private val from = now.minus(90, ChronoUnit.DAYS)

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO league_core (id, uid, name, available, auto_generated, match_collect) VALUES (10, 'lg1', 'EPL', true, false, 'FINISHED')",
        )
        jdbc.update(
            "INSERT INTO league_core (id, uid, name, available, auto_generated, match_collect) VALUES (11, 'lg2', 'Cup', true, false, 'NONE')",
        )
        jdbc.update(
            "INSERT INTO league_season_core (id, league_core_id, season_year, current) VALUES (20, 10, 2025, false)",
        )
        jdbc.update(
            "INSERT INTO league_season_core (id, league_core_id, season_year, current) VALUES (21, 10, 2026, true)",
        )
        jdbc.update(
            "INSERT INTO league_season_core (id, league_core_id, season_year, current) VALUES (22, 11, 2026, true)",
        )
        team(30, "home-team", "Brighton")
        team(31, "away-team", "Chelsea")
        player(40, "p-home")
        player(41, "p-away")
        // 경기 하나: 홈 선수 1, 원정 선수 1, 연결 안 된 원정 선수 1
        fixture(id = 50, uid = "fx1", daysAgo = 3)
        playerRow(
            fixture = 50,
            side = "home",
            matchPlayerId = 70,
            apiPlayerId = 60,
            playerCoreId = 40,
            rating = 7.4,
            shots = 3,
        )
        playerRow(
            fixture = 50,
            side = "away",
            matchPlayerId = 71,
            apiPlayerId = 61,
            playerCoreId = 41,
            rating = 6.6,
            shots = 1,
        )
        playerRow(
            fixture = 50,
            side = "away",
            matchPlayerId = 72,
            apiPlayerId = 62,
            playerCoreId = null,
            rating = 6.0,
            shots = 0,
        )
    }

    @Test
    @DisplayName("종료 경기의 홈·원정 선수 기록을 원본 그대로 읽고, core 에 연결 안 된 행은 개수만 센다")
    fun loadsBothSides() {
        val loaded = source.load(from, now)

        assertThat(loaded.unlinkedRows).isEqualTo(1)
        assertThat(loaded.appearances.map { it.playerId to it.teamId })
            .containsExactlyInAnyOrder(40L to 30L, 41L to 31L)
        val home = loaded.appearances.first { it.playerId == 40L }
        assertThat(home.rating).isEqualTo(7.4)
        assertThat(home.stats).isEqualTo(
            MatchStats(shots = 3, fouls = 2, passesCompleted = 45, passesAttempted = 50),
        )
        assertThat(home.position).isEqualTo("M")
        assertThat(home.teamPasses).isEqualTo(400)
        assertThat(home.teamStatsPresent).isTrue()
    }

    @Test
    @DisplayName("다른 대회 경기도 어느 대회인지와 함께 읽고, 기간 밖 경기와 끝나지 않은 경기는 읽지 않는다")
    fun loadsAcrossCompetitionsWithinPeriod() {
        fixture(id = 51, uid = "cup", daysAgo = 5, season = 22)
        fixture(id = 52, uid = "edge", daysAgo = 90)
        fixture(id = 53, uid = "old", daysAgo = 91)
        fixture(id = 54, uid = "live", daysAgo = 0, status = "2H")
        (51L..54L).forEach { statRow(fixture = it, matchPlayerId = it + 1000, apiPlayerId = 60) }

        val loaded = source.load(from, now)

        assertThat(loaded.appearances.filter { it.playerId == 40L }.map { it.fixtureId })
            .containsExactlyInAnyOrder(50L, 51L, 52L)
        assertThat(loaded.appearances.associate { it.fixtureId to it.leagueId })
            .isEqualTo(mapOf(50L to 10L, 51L to 11L, 52L to 10L))
    }

    @Test
    @DisplayName("경기 → 홈·원정")
    fun findsFixtureContext() {
        val context = fixtureContext.find("fx1")!!

        assertThat(context.home!!.uid).isEqualTo("home-team")
        assertThat(context.away!!.name).isEqualTo("Chelsea")
        assertThat(fixtureContext.find("missing")).isNull()
    }

    @Test
    @DisplayName("다시 계산 → 저장 → 조회까지 돌고, 같은 입력으로 다시 돌리면 한 행도 쓰지 않는다")
    fun refreshEndToEnd() {
        val refresher =
            PlayerFormRefresher(
                source = source,
                store = store,
                rules = listOf(ProvisionalMatchRule(), MissingRatingsRule(), BrokenTeamStatsRule()),
                settings = PlayerFormSettings(minGames = 1),
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

        val first = (refresher.refresh() as DomainResult.Success).value
        val second = (refresher.refresh() as DomainResult.Success).value

        assertThat(first.changes).isEqualTo(FormChanges(2, 0, 2, 0))
        assertThat(second.changes).isEqualTo(FormChanges(0, 0, 0, 0))
        val detail = store.findByPlayer(40).single()
        assertThat(detail.team.name).isEqualTo("Brighton")
        assertThat(detail.league.name).isEqualTo("EPL")
        assertThat(detail.form.avgRating).isEqualTo(7.4)
        // 모두 한 경기뿐인 대회라 선수끼리 비교할 수 없어 점수 없이 기록만 저장된다
        assertThat(detail.form.formScore).isNull()
        val match = detail.matches.single()
        assertThat(match.fixture!!.fixtureUid).isEqualTo("fx1")
        assertThat(match.fixture!!.awayTeamName).isEqualTo("Chelsea")
        assertThat(match.stats)
            .isEqualTo(MatchStats(shots = 3, fouls = 2, passesCompleted = 45, passesAttempted = 50))
    }

    @Test
    @DisplayName("바뀐 행만 고치고, 최근 5경기에서 밀려난 경기와 대상에서 빠진 선수는 지운다")
    fun syncsOnlyDifferences() {
        val untouched = form(player = 41, team = 31, fixtures = listOf(1))
        store.sync(listOf(form(40, 30, listOf(5, 4, 3, 2, 1)), untouched, form(42, 30, listOf(1))))

        val changes = store.sync(listOf(form(40, 30, listOf(6, 5, 4, 3, 2), score = null), untouched))

        // 40: 폼 1행, 새 경기 1행 + 순서가 밀린 4행. 42: 폼과 경기 삭제
        assertThat(changes).isEqualTo(FormChanges(1, 1, 5, 2))
        assertThat(
            jdbc.queryForList(
                "SELECT fixture_core_id FROM player_recent_match_stats WHERE player_core_id = 40 ORDER BY recent_order",
                Long::class.java,
            ),
        ).containsExactly(6L, 5L, 4L, 3L, 2L)
        assertThat(store.findByPlayer(40).single().form.formScore).isNull()
    }

    @Test
    @DisplayName("팀들의 폼을 대회별로, 계산에 쓴 경기를 최신순으로 읽고, 다른 팀 폼은 읽지 않는다")
    fun findsFormsByTeams() {
        team(77, "other-team", "Other")
        fixture(id = 51, uid = "cup", daysAgo = 5, season = 22)
        store.sync(
            listOf(
                form(40, 30, listOf(50, 999_999)),
                form(40, 30, listOf(51), league = 11, score = null),
                form(41, 31, listOf(50)),
                form(40, 77, listOf(50)),
            ),
        )

        val forms = store.findByTeams(listOf(30L, 31L)).associateBy { Triple(it.team.uid, it.playerId, it.league.name) }

        assertThat(forms.keys).containsExactlyInAnyOrder(
            Triple("home-team", 40L, "EPL"),
            Triple("home-team", 40L, "Cup"),
            Triple("away-team", 41L, "EPL"),
        )
        val league = forms.getValue(Triple("home-team", 40L, "EPL"))
        assertThat(league.form.formScore).isEqualTo(55.0)
        assertThat(league.matches.map { it.fixture?.fixtureUid }).containsExactly("fx1", null)
        val cup = forms.getValue(Triple("home-team", 40L, "Cup"))
        assertThat(cup.form.formScore).isNull()
        assertThat(cup.matches.single().fixture!!.kickoff).isEqualTo(now.minus(5, ChronoUnit.DAYS))
    }

    @Test
    @DisplayName("한 선수의 폼을 팀과 대회별로 나눠 읽고, 다른 선수의 폼은 읽지 않는다")
    fun findsFormsByPlayer() {
        store.sync(
            listOf(
                form(40, 30, listOf(50)),
                form(40, 30, listOf(51), league = 11),
                form(40, 31, listOf(50)),
                form(41, 31, listOf(50)),
            ),
        )

        val forms = store.findByPlayer(40)

        assertThat(forms.map { it.team.uid to it.league.uid })
            .containsExactlyInAnyOrder("home-team" to "lg1", "home-team" to "lg2", "away-team" to "lg1")
        assertThat(forms).allSatisfy { assertThat(it.matches).hasSize(1) }
        assertThat(store.findByPlayer(999)).isEmpty()
    }

    @Test
    @DisplayName("uid 로 팀과 선수를 찾는다")
    fun findsCoreRefsByUid() {
        assertThat(names.findTeam("home-team")).isEqualTo(CoreRef(30, "home-team", "Brighton"))
        assertThat(names.findPlayer("p-home")).isEqualTo(CoreRef(40, "p-home", "name-p-home"))
        assertThat(names.findTeam("p-home")).isNull()
        assertThat(names.findLeagues(listOf(11))).isEqualTo(mapOf(11L to CoreRef(11, "lg2", "Cup")))
    }

    @Test
    @DisplayName("선수단은 중복 등록이 있어도 한 번만 나온다")
    fun findsSquadMembers() {
        squad(30, 40)
        squad(30, 40)
        squad(31, 41)

        val members = squads.findMembers(listOf(30L))

        assertThat(members).containsExactly(SquadMember(30, 40, "p-home", "name-p-home"))
        assertThat(squads.findMembers(emptyList())).isEmpty()
    }

    @Test
    @DisplayName("경기가 core 에서 사라져도 계산에 쓴 통계는 남고 경기 정보만 null 이다")
    fun detailSurvivesDeletedFixture() {
        store.sync(listOf(form(40, 30, listOf(999_999))))

        val match = store.findByPlayer(40).single().matches.single()

        assertThat(match.fixture).isNull()
        assertThat(match.stats).isEqualTo(MatchStats(goals = 1))
    }

    @Test
    @DisplayName("다른 곳에서 계산 중이면 실행하지 않는다")
    fun exclusivelyReturnsNullWhenLocked() {
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { other ->
            other.createStatement().use { it.execute("SELECT pg_advisory_lock(7301, 0)") }

            assertThat(store.exclusively { "ran" }).isNull()
        }
        assertThat(store.exclusively { "ran" }).isEqualTo("ran")
    }

    @Test
    @DisplayName("경기 통계 저장이 실패하면 앞서 쓴 폼도 함께 되돌린다")
    fun rollsBackBothTables() {
        TestTransaction.end()
        val overflow = form(40, 30, listOf(1)).let { f -> f.copy(matches = f.matches.map { it.copy(rating = 1000.0) }) }

        assertThatThrownBy { store.exclusively { store.sync(listOf(overflow)) } }.isNotNull()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_form", Int::class.java)).isZero()
    }

    private fun form(
        player: Long,
        team: Long,
        fixtures: List<Long>,
        score: Double? = 55.0,
        league: Long = 10,
    ) = PlayerForm(
        teamId = team,
        playerId = player,
        leagueId = league,
        position = "M",
        formScore = score,
        avgRating = 7.1,
        adjustedRating = 7.0,
        qualifyingGames = 2,
        eligible = score != null,
        matches =
            fixtures.map {
                FormAppearance(it, now, league, team, player, "M", 90, 7.1, MatchStats(goals = 1))
            },
    )

    private fun squad(
        team: Long,
        player: Long,
    ) {
        jdbc.update("INSERT INTO team_player_core (team_core_id, player_core_id) VALUES (?, ?)", team, player)
    }

    private fun team(
        id: Long,
        uid: String,
        name: String,
    ) {
        jdbc.update(
            "INSERT INTO team_core (id, uid, name, national, auto_generated) VALUES (?, ?, ?, false, false)",
            id,
            uid,
            name,
        )
    }

    private fun player(
        id: Long,
        uid: String,
    ) {
        jdbc.update(
            "INSERT INTO player_core (id, uid, name, auto_generated) VALUES (?, ?, ?, false)",
            id,
            uid,
            "name-$uid",
        )
    }

    /** 경기와 홈(id+100)/원정(id+200) 경기 팀, 팀 통계(id+300/id+400)를 만듭니다. */
    private fun fixture(
        id: Long,
        uid: String,
        daysAgo: Long,
        season: Long = 21,
        status: String = "FT",
    ) {
        val kickoff = Timestamp.from(now.minus(daysAgo, ChronoUnit.DAYS))
        jdbc.update(
            """
            INSERT INTO fixture_core (id, uid, kickoff, status_code, home_team_id, away_team_id, finished, available, auto_generated, league_season_id)
            VALUES (?, ?, ?, ?, 30, 31, true, false, false, ?)
            """.trimIndent(),
            id,
            uid,
            kickoff,
            status,
            season,
        )
        jdbc.update(
            "INSERT INTO apisports_match_team_stat (id, total_passes) VALUES (?, 400), (?, 380)",
            id + 300,
            id + 400,
        )
        jdbc.update(
            "INSERT INTO apisports_match_team (id, team_statistics_id) VALUES (?, ?), (?, ?)",
            id + 100,
            id + 300,
            id + 200,
            id + 400,
        )
        jdbc.update(
            """
            INSERT INTO fixture_api_sports (id, fixture_core_id, api_id, prevent_update, available, home_team_id, away_team_id)
            VALUES (?, ?, ?, false, false, ?, ?)
            """.trimIndent(),
            id,
            id,
            id,
            id + 100,
            id + 200,
        )
    }

    private fun playerRow(
        fixture: Long,
        side: String,
        matchPlayerId: Long,
        apiPlayerId: Long,
        playerCoreId: Long?,
        rating: Double,
        shots: Int,
    ) {
        jdbc.update(
            "INSERT INTO player_apisports (id, player_core_id, api_id, name, prevent_update) VALUES (?, ?, ?, 'api', false)",
            apiPlayerId,
            playerCoreId,
            apiPlayerId,
        )
        statRow(fixture, matchPlayerId, apiPlayerId, side, rating, shots)
    }

    private fun statRow(
        fixture: Long,
        matchPlayerId: Long,
        apiPlayerId: Long,
        side: String = "home",
        rating: Double = 7.0,
        shots: Int = 1,
    ) {
        val matchTeamId = fixture + if (side == "home") 100 else 200
        jdbc.update(
            """
            INSERT INTO apisports_match_player (id, match_player_uid, player_apisports_id, name, position, substitute, match_team_id)
            VALUES (?, ?, ?, 'mp', 'M', false, ?)
            """.trimIndent(),
            matchPlayerId,
            "mp-$matchPlayerId",
            apiPlayerId,
            matchTeamId,
        )
        jdbc.update(
            """
            INSERT INTO apisports_match_player_stat (match_player_id, minutes_played, position, rating, shots_total, fouls_committed, passes_total, passes_accuracy)
            VALUES (?, 90, 'M', ?, ?, 2, 50, 45)
            """.trimIndent(),
            matchPlayerId,
            rating,
            shots,
        )
    }

    companion object {
        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> =
            PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"))
                .withDatabaseName("footballay")
                .withUsername("test")
                .withPassword("test")

        @DynamicPropertySource
        @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("spring.datasource.driver-class-name") { "org.postgresql.Driver" }
            registry.add("spring.flyway.enabled") { "true" }
            registry.add("spring.jpa.hibernate.ddl-auto") { "validate" }
        }
    }
}
