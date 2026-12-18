package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.port.FormSource
import com.footballay.core.domain.playerform.port.FormSourcePort
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant

/**
 * ApiSports 테이블에서 폼 계산 재료를 읽습니다.
 *
 * 리그 시즌 경기 → 경기 팀(홈/원정) → 출전 → 통계로 내려가는 정방향 조회입니다.
 * `fixture_core(league_season_id, kickoff)` 인덱스로 시즌 경기만 고른 뒤 PK, `match_team_id` 인덱스(V16),
 * `match_player_id` 유니크로 내려갑니다. EPL 한 시즌 전체가 약 1만 행입니다.
 *
 * 통계를 INNER JOIN 하므로 통계 없이 쌓인 출전 행은 들어오지 않습니다. 팀 통계는 없는 경기도 "깨진 경기"로
 * 판단해야 하므로 LEFT JOIN 합니다.
 */
@Component
class ApiSportsFormSourceAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : FormSourcePort {
    override fun findCurrentSeasonId(leagueUid: String): Long? =
        jdbc
            .query(
                """
                SELECT ls.id
                FROM league_season_core ls
                JOIN league_core lc ON lc.id = ls.league_core_id
                WHERE lc.uid = :leagueUid AND ls.current = TRUE
                ORDER BY ls.season_year DESC
                LIMIT 1
                """.trimIndent(),
                mapOf("leagueUid" to leagueUid),
            ) { rs, _ -> rs.getLong(1) }
            .firstOrNull()

    override fun findRefreshTargetLeagueUids(): List<String> =
        jdbc.query(
            "SELECT uid FROM league_core WHERE match_collect <> 'NONE' ORDER BY id",
            emptyMap<String, Any>(),
        ) { rs, _ -> rs.getString(1) }

    override fun load(
        leagueSeasonId: Long,
        kickoffBefore: Instant,
    ): FormSource {
        var unlinked = 0
        val appearances = mutableListOf<FormAppearance>()
        jdbc.query(
            LOAD_SQL,
            mapOf("leagueSeasonId" to leagueSeasonId, "before" to Timestamp.from(kickoffBefore)),
        ) { rs ->
            val playerId = rs.getNullableLong("player_core_id")
            if (playerId == null) {
                unlinked++
            } else {
                appearances += rs.toAppearance(playerId)
            }
        }
        return FormSource(appearances, unlinked)
    }

    private fun ResultSet.toAppearance(playerId: Long) =
        FormAppearance(
            fixtureId = getLong("fixture_id"),
            kickoff = getTimestamp("kickoff").toInstant(),
            teamId = getLong("team_id"),
            playerId = playerId,
            position = getString("position"),
            minutes = getNullableInt("minutes_played") ?: 0,
            rating = getDouble("rating").takeUnless { wasNull() },
            goals = getNullableInt("goals_total"),
            assists = getNullableInt("assists"),
            shotsTotal = getNullableInt("shots_total"),
            shotsOnTarget = getNullableInt("shots_on_target"),
            keyPasses = getNullableInt("key_passes"),
            passesTotal = getNullableInt("passes_total"),
            passesAccurate = getNullableInt("passes_accuracy"),
            tackles = getNullableInt("tackles_total"),
            interceptions = getNullableInt("interceptions"),
            duelsTotal = getNullableInt("duels_total"),
            duelsWon = getNullableInt("duels_won"),
            dribblesSuccess = getNullableInt("dribbles_success"),
            saves = getNullableInt("saves"),
            teamStatsPresent = getBoolean("team_stats_present"),
            teamPasses = getNullableInt("team_passes"),
        )

    private fun ResultSet.getNullableInt(column: String): Int? = getInt(column).takeUnless { wasNull() }

    private fun ResultSet.getNullableLong(column: String): Long? = getLong(column).takeUnless { wasNull() }

    private companion object {
        val LOAD_SQL =
            """
            WITH season_fixture AS (
                SELECT f.id, f.kickoff, f.home_team_id, f.away_team_id,
                       fa.home_team_id AS home_match_team_id, fa.away_team_id AS away_match_team_id
                FROM fixture_core f
                JOIN fixture_api_sports fa ON fa.fixture_core_id = f.id
                WHERE f.league_season_id = :leagueSeasonId
                  AND f.status_code IN ('FT', 'AET', 'PEN')
                  AND f.kickoff IS NOT NULL
                  AND f.kickoff < :before
            ),
            side AS (
                SELECT id AS fixture_id, kickoff, home_team_id AS team_id, home_match_team_id AS match_team_id FROM season_fixture
                UNION ALL
                SELECT id, kickoff, away_team_id, away_match_team_id FROM season_fixture
            )
            SELECT s.fixture_id, s.kickoff, s.team_id, pa.player_core_id,
                   COALESCE(st.position, mp.position) AS position,
                   st.minutes_played, st.rating, st.goals_total, st.assists, st.shots_total, st.shots_on_target,
                   st.key_passes, st.passes_total, st.passes_accuracy, st.tackles_total, st.interceptions,
                   st.duels_total, st.duels_won, st.dribbles_success, st.saves,
                   (ts.id IS NOT NULL) AS team_stats_present, ts.total_passes AS team_passes
            FROM side s
            JOIN apisports_match_team mt ON mt.id = s.match_team_id
            LEFT JOIN apisports_match_team_stat ts ON ts.id = mt.team_statistics_id
            JOIN apisports_match_player mp ON mp.match_team_id = mt.id
            JOIN apisports_match_player_stat st ON st.match_player_id = mp.id
            LEFT JOIN player_apisports pa ON pa.id = mp.player_apisports_id
            WHERE s.team_id IS NOT NULL
            """.trimIndent()
    }
}
