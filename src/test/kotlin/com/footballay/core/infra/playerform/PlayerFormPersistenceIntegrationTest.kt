package com.footballay.core.infra.playerform

import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.domain.playerform.metric.PassAccuracyMetric
import com.footballay.core.domain.playerform.metric.ShotsMetric
import com.footballay.core.domain.playerform.model.MetricStat
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.rule.BrokenTeamStatsRule
import com.footballay.core.domain.playerform.rule.MissingRatingsRule
import com.footballay.core.domain.playerform.rule.ProvisionalMatchRule
import com.footballay.core.domain.playerform.rule.RecentlyActiveTeamSelector
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** 실제 PostgreSQL 에 V20 migration 을 적용하고 원본 읽기, 통째 교체, 조회를 검증합니다. */
@Testcontainers
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    JdbcPlayerFormStore::class,
    ApiSportsFormSourceAdapter::class,
    FixtureContextAdapter::class,
    JacksonAutoConfiguration::class,
)
class PlayerFormPersistenceIntegrationTest {
    @Autowired lateinit var jdbc: JdbcTemplate

    @Autowired lateinit var store: JdbcPlayerFormStore

    @Autowired lateinit var source: ApiSportsFormSourceAdapter

    @Autowired lateinit var fixtureContext: FixtureContextAdapter

    private val now = Instant.parse("2026-10-20T00:00:00Z")

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO league_core (id, uid, name, available, auto_generated, match_collect) VALUES (10, 'lg1', 'EPL', true, false, 'FINISHED')",
        )
        jdbc.update(
            "INSERT INTO league_core (id, uid, name, available, auto_generated, match_collect) VALUES (11, 'lg2', 'Other', true, false, 'NONE')",
        )
        jdbc.update(
            "INSERT INTO league_season_core (id, league_core_id, season_year, current) VALUES (20, 10, 2025, false)",
        )
        jdbc.update(
            "INSERT INTO league_season_core (id, league_core_id, season_year, current) VALUES (21, 10, 2026, true)",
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
    @DisplayName("현재 시즌과 경기 수집 대상 리그를 찾는다")
    fun findsCurrentSeasonAndTargets() {
        assertThat(source.findCurrentSeasonId("lg1")).isEqualTo(21L)
        assertThat(source.findCurrentSeasonId("missing")).isNull()
        assertThat(source.findRefreshTargetLeagueUids()).containsExactly("lg1")
    }

    @Test
    @DisplayName("시즌 종료 경기의 홈·원정 선수 기록을 읽고, core 에 연결 안 된 행은 개수만 센다")
    fun loadsBothSides() {
        val loaded = source.load(21, now)

        assertThat(loaded.unlinkedRows).isEqualTo(1)
        assertThat(
            loaded.appearances.map {
                it.playerId to it.teamId
            },
        ).containsExactlyInAnyOrder(40L to 30L, 41L to 31L)
        val home = loaded.appearances.first { it.playerId == 40L }
        assertThat(home.rating).isEqualTo(7.4)
        assertThat(home.shotsTotal).isEqualTo(3)
        assertThat(home.position).isEqualTo("M")
        assertThat(home.teamPasses).isEqualTo(400)
        assertThat(home.teamStatsPresent).isTrue()
    }

    @Test
    @DisplayName("경기 → 리그·홈·원정")
    fun findsFixtureContext() {
        val context = fixtureContext.find("fx1")!!

        assertThat(context.leagueUid).isEqualTo("lg1")
        assertThat(context.home!!.uid).isEqualTo("home-team")
        assertThat(context.away!!.name).isEqualTo("Chelsea")
        assertThat(fixtureContext.find("missing")).isNull()
    }

    @Test
    @DisplayName("계산 → 통째 교체 → 팀·선수 조회까지 실제 DB 로 돈다")
    fun refreshEndToEnd() {
        val refresher =
            PlayerFormRefresher(
                source = source,
                store = store,
                rules = listOf(ProvisionalMatchRule(), MissingRatingsRule(), BrokenTeamStatsRule()),
                teamSelector = RecentlyActiveTeamSelector(),
                metrics = listOf(ShotsMetric(), PassAccuracyMetric()),
                settings = PlayerFormSettings(minGames = 1),
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

        val report = (refresher.refresh("lg1") as DomainResult.Success).value
        val twice = (refresher.refresh("lg1") as DomainResult.Success).value

        assertThat(report.players).isEqualTo(2)
        assertThat(twice.players).isEqualTo(2)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_form", Int::class.java)).isEqualTo(2)
        val byTeam = store.findByTeams("LEAGUE:lg1", listOf(30L, 31L))
        assertThat(byTeam.map { it.playerUid }).containsExactlyInAnyOrder("p-home", "p-away")
        val home = store.findByPlayerUids(listOf("p-home")).single()
        assertThat(home.teamName).isEqualTo("Brighton")
        assertThat(home.stats.getValue("shots").total).isEqualTo(3)
        assertThat(home.stats.getValue("pass_accuracy").ratio).isEqualTo(0.9)
        assertThat(
            jdbc.queryForObject("SELECT jsonb_typeof(stats) FROM player_form LIMIT 1", String::class.java),
        ).isEqualTo("object")
    }

    @Test
    @DisplayName("FK 가 없어 core 에 없는 선수 id 도 저장되고, 조회 때는 core 조인으로 빠진다")
    fun orphanRowsAreDroppedOnRead() {
        val stats = mapOf("shots" to MetricStat(total = 1, per90 = 1.0))
        val orphan = PlayerForm(999_999, 30, "M", 60.0, 7.0, 2, 180, true, stats)
        val real = PlayerForm(40, 30, "M", 55.0, 7.0, 2, 180, true, stats)

        assertThat(store.replace("LEAGUE:lg1", listOf(orphan, real), now)).isTrue()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_form", Int::class.java)).isEqualTo(2)
        assertThat(store.findByTeams("LEAGUE:lg1", listOf(30L)).map { it.playerUid }).containsExactly("p-home")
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
    ) {
        val kickoff = Timestamp.from(now.minus(daysAgo, ChronoUnit.DAYS))
        jdbc.update(
            """
            INSERT INTO fixture_core (id, uid, kickoff, status_code, home_team_id, away_team_id, finished, available, auto_generated, league_season_id)
            VALUES (?, ?, ?, 'FT', 30, 31, true, false, false, 21)
            """.trimIndent(),
            id,
            uid,
            kickoff,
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
        val matchTeamId = fixture + if (side == "home") 100 else 200
        jdbc.update(
            "INSERT INTO player_apisports (id, player_core_id, api_id, name, prevent_update) VALUES (?, ?, ?, 'api', false)",
            apiPlayerId,
            playerCoreId,
            apiPlayerId,
        )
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
            INSERT INTO apisports_match_player_stat (match_player_id, minutes_played, position, rating, shots_total, passes_total, passes_accuracy)
            VALUES (?, 90, 'M', ?, ?, 50, 45)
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
            registry.add("spring.jpa.hibernate.ddl-auto") { "none" }
        }
    }
}
