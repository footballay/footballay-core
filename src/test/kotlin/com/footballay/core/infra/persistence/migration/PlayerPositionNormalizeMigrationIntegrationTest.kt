package com.footballay.core.infra.persistence.migration

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.sql.DriverManager

/** #71: 실제 PostgreSQL에서 선수 포지션 정규화 마이그레이션(V17)을 검증합니다. */
@Testcontainers
class PlayerPositionNormalizeMigrationIntegrationTest {
    /** 입력 position → V17 이후 기대값 (ApiSportsPlayerPositionPolicy와 같은 규칙, 모르는 값과 NULL은 그대로) */
    private val cases: List<Pair<String?, String?>> =
        listOf(
            "Goalkeeper" to "G",
            "Defender" to "D",
            "Midfielder" to "M",
            "Attacker" to "F",
            " attacker " to "F",
            "\tMIDFIELDER\n" to "M",
            "G" to "G",
            "f" to "F",
            " d " to "D",
            "Winger" to "Winger",
            "" to "",
            null to null,
        )

    @Test
    @DisplayName("V17은 player_apisports와 player_core의 알려진 포지션만 한 글자로 바꾸고 나머지는 그대로 둔다")
    fun normalizesKnownPositionsOnly() {
        fun flyway(target: String? = null): Flyway {
            val configuration =
                Flyway
                    .configure()
                    .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
                    .locations("classpath:db/migration")
            if (target != null) configuration.target(target)
            return configuration.load()
        }
        flyway("16").migrate()

        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { connection ->
            cases.forEachIndexed { index, (position, _) ->
                connection
                    .prepareStatement(
                        "INSERT INTO player_core(uid, name, position, auto_generated) VALUES (?, ?, ?, true)",
                    )
                    .use {
                        it.setString(1, "pos-core-$index")
                        it.setString(2, "Player $index")
                        it.setString(3, position)
                        it.executeUpdate()
                    }
                connection
                    .prepareStatement(
                        "INSERT INTO player_apisports(api_id, name, position, prevent_update) VALUES (?, ?, ?, false)",
                    )
                    .use {
                        it.setLong(1, 10_000L + index)
                        it.setString(2, "Player $index")
                        it.setString(3, position)
                        it.executeUpdate()
                    }
            }

            val migration = flyway("17")
            assertThat(migration.migrate().migrationsExecuted).isEqualTo(1)
            migration.validate()

            cases.forEachIndexed { index, (input, expected) ->
                connection.prepareStatement("SELECT position FROM player_core WHERE uid = ?").use {
                    it.setString(1, "pos-core-$index")
                    it.executeQuery().use { rs ->
                        check(rs.next())
                        assertThat(rs.getString(1)).describedAs("player_core input=[%s]", input).isEqualTo(expected)
                    }
                }
                connection.prepareStatement("SELECT position FROM player_apisports WHERE api_id = ?").use {
                    it.setLong(1, 10_000L + index)
                    it.executeQuery().use { rs ->
                        check(rs.next())
                        assertThat(
                            rs.getString(1),
                        ).describedAs("player_apisports input=[%s]", input).isEqualTo(expected)
                    }
                }
            }

            assertThat(migration.migrate().migrationsExecuted).isZero()
        }
    }

    private companion object {
        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> =
            PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"))
                .withDatabaseName("footballay_player_position_test")
                .withUsername("test")
                .withPassword("test")
    }
}
