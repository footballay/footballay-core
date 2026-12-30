package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormChanges
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.port.FormMatch
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormDetail
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.RecentFixture
import com.footballay.core.domain.playerform.port.RecentMatch
import com.footballay.core.domain.playerform.port.TeamPlayerForm
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.sql.Statement

/**
 * `player_form`, `player_recent_match_stats` 저장과 조회. PostgreSQL 전용입니다(`ON CONFLICT`, advisory lock).
 *
 * JPA 대신 JDBC 를 씁니다. 값이 달라진 행만 고치는 `ON CONFLICT ... WHERE ... IS DISTINCT FROM` 이 JPA 에 없기 때문입니다.
 */
@Component
class JdbcPlayerFormStore(
    private val jdbc: NamedParameterJdbcTemplate,
) : PlayerFormStore {
    /** 잠금은 트랜잭션이 끝나면 풀립니다. 커밋 전까지 다른 조회는 두 테이블 모두 이전 결과를 봅니다. */
    @Transactional
    override fun <T : Any> exclusively(work: () -> T): T? {
        val locked =
            jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(:namespace, 0)",
                mapOf("namespace" to LOCK_NAMESPACE),
                Boolean::class.java,
            ) ?: false
        return if (locked) work() else null
    }

    @Transactional
    override fun sync(forms: List<PlayerForm>): FormChanges {
        val formRows = forms.map(::formRow)
        val matchRows =
            forms.flatMap { form -> form.matches.mapIndexed { index, match -> matchRow(match, index + 1) } }
        return FormChanges(
            formsWritten = FORM_TABLE.upsert(formRows),
            formsDeleted = FORM_TABLE.deleteAllExcept(formRows),
            matchesWritten = MATCH_TABLE.upsert(matchRows),
            matchesDeleted = MATCH_TABLE.deleteAllExcept(matchRows),
        )
    }

    override fun findByTeams(teamIds: Collection<Long>): List<TeamPlayerForm> {
        if (teamIds.isEmpty()) return emptyList()
        val rowsByPlayer = LinkedHashMap<Pair<Long, Long>, Pair<FormSummary, MutableList<FormMatch>>>()
        jdbc.query(TEAMS_SQL, mapOf("teamIds" to teamIds)) { rs ->
            val key = rs.getLong("team_core_id") to rs.getLong("player_core_id")
            rowsByPlayer.getOrPut(key) { rs.toForm() to mutableListOf() }.second +=
                FormMatch(rs.getString("fixture_uid"), rs.getInt("match_minutes"), rs.toStats())
        }
        return rowsByPlayer.map { (key, value) -> TeamPlayerForm(key.first, key.second, value.first, value.second) }
    }

    override fun findDetail(
        teamUid: String,
        playerUid: String,
    ): PlayerFormDetail? {
        var detail: PlayerFormDetail? = null
        val matches = mutableListOf<RecentMatch>()
        jdbc.query(DETAIL_SQL, mapOf("teamUid" to teamUid, "playerUid" to playerUid)) { rs ->
            if (detail == null) {
                detail =
                    PlayerFormDetail(
                        playerUid = rs.getString("player_uid"),
                        playerName = rs.getString("player_name"),
                        teamUid = rs.getString("team_uid"),
                        teamName = rs.getString("team_name"),
                        form = rs.toForm(),
                        matches = matches,
                    )
            }
            matches += rs.toMatch()
        }
        return detail
    }

    private fun formRow(form: PlayerForm): Map<String, Any?> =
        mapOf(
            "team_core_id" to form.teamId,
            "player_core_id" to form.playerId,
            "position" to form.position,
            "form_score" to form.formScore,
            "avg_rating" to form.avgRating,
            "adjusted_rating" to form.adjustedRating,
            "games" to form.games,
            "qualifying_games" to form.qualifyingGames,
            "minutes" to form.minutes,
            "eligible" to form.eligible,
        )

    private fun matchRow(
        match: FormAppearance,
        recentOrder: Int,
    ): Map<String, Any?> =
        mapOf(
            "team_core_id" to match.teamId,
            "player_core_id" to match.playerId,
            "fixture_core_id" to match.fixtureId,
            "recent_order" to recentOrder,
            "minutes" to match.minutes,
            "rating" to match.rating,
            "goals" to match.stats.goals,
            "assists" to match.stats.assists,
            "shots" to match.stats.shots,
            "shots_on_target" to match.stats.shotsOnTarget,
            "key_passes" to match.stats.keyPasses,
            "tackles" to match.stats.tackles,
            "interceptions" to match.stats.interceptions,
            "dribbles" to match.stats.dribbles,
            "saves" to match.stats.saves,
            "fouls" to match.stats.fouls,
            "passes_completed" to match.stats.passesCompleted,
            "passes_attempted" to match.stats.passesAttempted,
            "duels_won" to match.stats.duelsWon,
            "duels_total" to match.stats.duelsTotal,
        )

    private fun ResultSet.toForm() =
        FormSummary(
            position = getString("position"),
            formScore = getBigDecimal("form_score")?.toDouble(),
            avgRating = getBigDecimal("avg_rating")?.toDouble(),
            adjustedRating = getBigDecimal("adjusted_rating")?.toDouble(),
            games = getInt("games"),
            qualifyingGames = getInt("qualifying_games"),
            minutes = getInt("minutes"),
            eligible = getBoolean("eligible"),
        )

    private fun ResultSet.toMatch() =
        RecentMatch(
            fixture =
                getString("fixture_uid")?.let {
                    RecentFixture(
                        fixtureUid = it,
                        kickoff = getTimestamp("kickoff")?.toInstant(),
                        leagueName = getString("league_name"),
                        homeTeamName = getString("home_team_name"),
                        awayTeamName = getString("away_team_name"),
                        goalsHome = getNullableInt("goals_home"),
                        goalsAway = getNullableInt("goals_away"),
                    )
                },
            minutes = getInt("match_minutes"),
            rating = getBigDecimal("rating")?.toDouble(),
            stats = toStats(),
        )

    private fun ResultSet.toStats() =
        MatchStats(
            goals = getNullableInt("goals"),
            assists = getNullableInt("assists"),
            shots = getNullableInt("shots"),
            shotsOnTarget = getNullableInt("shots_on_target"),
            keyPasses = getNullableInt("key_passes"),
            tackles = getNullableInt("tackles"),
            interceptions = getNullableInt("interceptions"),
            dribbles = getNullableInt("dribbles"),
            saves = getNullableInt("saves"),
            fouls = getNullableInt("fouls"),
            passesCompleted = getNullableInt("passes_completed"),
            passesAttempted = getNullableInt("passes_attempted"),
            duelsWon = getNullableInt("duels_won"),
            duelsTotal = getNullableInt("duels_total"),
        )

    private fun ResultSet.getNullableInt(column: String): Int? = getInt(column).takeUnless { wasNull() }

    /** 결과 테이블 하나. 컬럼 목록 하나에서 upsert 문을 만들어, 컬럼을 추가할 때 비교 조건을 빠뜨리지 않게 합니다. */
    private class ResultTable(
        val name: String,
        val keys: List<String>,
        values: List<String>,
    ) {
        /** 값이 하나라도 다른 행만 고칩니다. null 도 값으로 비교하려고 `<>` 대신 `IS DISTINCT FROM` 을 씁니다. */
        val upsertSql =
            """
            INSERT INTO $name (${(keys + values).joinToString()})
            VALUES (${(keys + values).joinToString { ":$it" }})
            ON CONFLICT (${keys.joinToString()}) DO UPDATE
            SET ${values.joinToString { "$it = EXCLUDED.$it" }}
            WHERE (${values.joinToString { "$name.$it" }}) IS DISTINCT FROM (${values.joinToString { "EXCLUDED.$it" }})
            """.trimIndent()
        val selectKeysSql = "SELECT ${keys.joinToString()} FROM $name"
        val deleteSql = "DELETE FROM $name WHERE ${keys.joinToString(" AND ") { "$it = :$it" }}"
    }

    private fun ResultTable.upsert(rows: List<Map<String, Any?>>): Int = batch(upsertSql, rows)

    private fun ResultTable.deleteAllExcept(rows: List<Map<String, Any?>>): Int {
        val kept = rows.mapTo(HashSet()) { row -> keys.map { row.getValue(it) as Long } }
        val stale =
            jdbc
                .query(selectKeysSql) { rs, _ -> keys.map { rs.getLong(it) } }
                .filter { it !in kept }
                .map { ids -> keys.zip(ids).toMap() }
        return batch(deleteSql, stale)
    }

    /** @return 실제로 바뀐 행 수 */
    private fun batch(
        sql: String,
        rows: List<Map<String, Any?>>,
    ): Int {
        if (rows.isEmpty()) return 0
        val counts = jdbc.batchUpdate(sql, rows.map { MapSqlParameterSource(it) }.toTypedArray())
        return counts.sumOf { if (it == Statement.SUCCESS_NO_INFO) 1 else it }
    }

    private companion object {
        /** advisory lock 첫 번째 키. 다른 기능의 잠금과 겹치지 않게 폼 전용 값을 씁니다. */
        const val LOCK_NAMESPACE = 7301

        val FORM_TABLE =
            ResultTable(
                name = "player_form",
                keys = listOf("team_core_id", "player_core_id"),
                values =
                    listOf(
                        "position",
                        "form_score",
                        "avg_rating",
                        "adjusted_rating",
                        "games",
                        "qualifying_games",
                        "minutes",
                        "eligible",
                    ),
            )

        val MATCH_TABLE =
            ResultTable(
                name = "player_recent_match_stats",
                keys = listOf("team_core_id", "player_core_id", "fixture_core_id"),
                values =
                    listOf(
                        "recent_order",
                        "minutes",
                        "rating",
                        "goals",
                        "assists",
                        "shots",
                        "shots_on_target",
                        "key_passes",
                        "tackles",
                        "interceptions",
                        "dribbles",
                        "saves",
                        "fouls",
                        "passes_completed",
                        "passes_attempted",
                        "duels_won",
                        "duels_total",
                    ),
            )

        const val FORM_COLUMNS =
            "pf.position, pf.form_score, pf.avg_rating, pf.adjusted_rating, pf.games, pf.qualifying_games, " +
                "pf.minutes, pf.eligible"

        const val STATS_COLUMNS =
            "s.minutes AS match_minutes, s.goals, s.assists, s.shots, s.shots_on_target, s.key_passes, s.tackles, " +
                "s.interceptions, s.dribbles, s.saves, s.fouls, s.passes_completed, s.passes_attempted, " +
                "s.duels_won, s.duels_total"

        /** 폼과 경기를 한 문장으로 읽어, 읽는 사이에 갱신이 끼어도 서로 다른 시점이 섞이지 않습니다. */
        val TEAMS_SQL =
            """
            SELECT pf.team_core_id, pf.player_core_id, $FORM_COLUMNS, $STATS_COLUMNS, f.uid AS fixture_uid
            FROM player_form pf
            JOIN player_recent_match_stats s
                ON s.team_core_id = pf.team_core_id AND s.player_core_id = pf.player_core_id
            LEFT JOIN fixture_core f ON f.id = s.fixture_core_id
            WHERE pf.team_core_id IN (:teamIds)
            ORDER BY pf.team_core_id, pf.player_core_id, s.recent_order
            """.trimIndent()

        /** [TEAMS_SQL] 과 같은 이유로 한 문장으로 읽습니다. */
        val DETAIL_SQL =
            """
            SELECT pc.uid AS player_uid, pc.name AS player_name, tc.uid AS team_uid, tc.name AS team_name,
                   $FORM_COLUMNS,
                   $STATS_COLUMNS, s.rating,
                   f.uid AS fixture_uid, f.kickoff, f.goals_home, f.goals_away, lc.name AS league_name,
                   ht.name AS home_team_name, awt.name AS away_team_name
            FROM team_core tc
            JOIN player_core pc ON pc.uid = :playerUid
            JOIN player_form pf ON pf.team_core_id = tc.id AND pf.player_core_id = pc.id
            JOIN player_recent_match_stats s
                ON s.team_core_id = pf.team_core_id AND s.player_core_id = pf.player_core_id
            LEFT JOIN fixture_core f ON f.id = s.fixture_core_id
            LEFT JOIN league_season_core ls ON ls.id = f.league_season_id
            LEFT JOIN league_core lc ON lc.id = ls.league_core_id
            LEFT JOIN team_core ht ON ht.id = f.home_team_id
            LEFT JOIN team_core awt ON awt.id = f.away_team_id
            WHERE tc.uid = :teamUid
            ORDER BY s.recent_order
            """.trimIndent()
    }
}
