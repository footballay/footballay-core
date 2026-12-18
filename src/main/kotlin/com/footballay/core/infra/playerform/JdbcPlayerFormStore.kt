package com.footballay.core.infra.playerform

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.domain.playerform.model.MetricStat
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.PlayerFormView
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant

/**
 * `player_form` 저장과 조회. PostgreSQL 전용입니다(jsonb, advisory lock).
 *
 * 교체는 JPA 대신 JDBC 묶음 저장으로 합니다. IDENTITY id 라 JPA 로는 한 줄마다 DB 를 한 번씩 오가기 때문입니다.
 * 조회는 core 테이블과 INNER JOIN 하므로, core 삭제·병합으로 사라진 선수의 남은 줄은 저절로 빠집니다.
 */
@Component
class JdbcPlayerFormStore(
    private val jdbc: NamedParameterJdbcTemplate,
    private val objectMapper: ObjectMapper,
) : PlayerFormStore {
    /**
     * 범위별 PostgreSQL 잠금을 잡고 지운 뒤 다시 씁니다. 커밋 전까지 다른 조회는 이전 결과를 보므로
     * 계산 중에 빈 목록이 보이지 않습니다. 잠금은 트랜잭션이 끝나면 풀립니다.
     */
    @Transactional
    override fun replace(
        scopeKey: String,
        forms: List<PlayerForm>,
        computedAt: Instant,
    ): Boolean {
        val locked =
            jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(:namespace, hashtext(:scopeKey))",
                mapOf("namespace" to LOCK_NAMESPACE, "scopeKey" to scopeKey),
                Boolean::class.java,
            ) ?: false
        if (!locked) return false

        jdbc.update("DELETE FROM player_form WHERE scope_key = :scopeKey", mapOf("scopeKey" to scopeKey))
        if (forms.isEmpty()) return true
        val computedAtParam = Timestamp.from(computedAt)
        val rows =
            forms
                .map { form ->
                    MapSqlParameterSource()
                        .addValue("scopeKey", scopeKey)
                        .addValue("playerId", form.playerId)
                        .addValue("teamId", form.teamId)
                        .addValue("position", form.position)
                        .addValue("formScore", form.formScore)
                        .addValue("avgRating", form.avgRating)
                        .addValue("games", form.games)
                        .addValue("minutes", form.minutes)
                        .addValue("eligible", form.eligible)
                        .addValue("stats", objectMapper.writeValueAsString(form.stats))
                        .addValue("computedAt", computedAtParam)
                }.toTypedArray()
        jdbc.batchUpdate(INSERT_SQL, rows)
        return true
    }

    override fun findByTeams(
        scopeKey: String,
        teamIds: Collection<Long>,
    ): List<PlayerFormView> {
        if (teamIds.isEmpty()) return emptyList()
        return jdbc.query(
            "$SELECT_SQL WHERE pf.scope_key = :scopeKey AND pf.team_core_id IN (:teamIds) ORDER BY pf.form_score DESC",
            mapOf("scopeKey" to scopeKey, "teamIds" to teamIds),
        ) { rs, _ -> rs.toView() }
    }

    override fun findByPlayerUids(playerUids: Collection<String>): List<PlayerFormView> {
        if (playerUids.isEmpty()) return emptyList()
        return jdbc.query(
            "$SELECT_SQL WHERE pc.uid IN (:playerUids) ORDER BY pf.form_score DESC",
            mapOf("playerUids" to playerUids),
        ) { rs, _ -> rs.toView() }
    }

    private fun ResultSet.toView() =
        PlayerFormView(
            scopeKey = getString("scope_key"),
            playerUid = getString("player_uid"),
            playerName = getString("player_name"),
            teamId = getLong("team_core_id"),
            teamUid = getString("team_uid"),
            teamName = getString("team_name"),
            position = getString("position"),
            formScore = getBigDecimal("form_score").toDouble(),
            avgRating = getBigDecimal("avg_rating")?.toDouble(),
            games = getInt("games"),
            minutes = getInt("minutes"),
            eligible = getBoolean("eligible"),
            stats = objectMapper.readValue(getString("stats"), STATS_TYPE),
            computedAt = getTimestamp("computed_at").toInstant(),
        )

    private companion object {
        /** advisory lock 첫 번째 키. 다른 기능의 잠금과 겹치지 않게 폼 전용 값을 씁니다. */
        const val LOCK_NAMESPACE = 7301

        val STATS_TYPE = object : TypeReference<Map<String, MetricStat>>() {}

        val INSERT_SQL =
            """
            INSERT INTO player_form (scope_key, player_core_id, team_core_id, position, form_score, avg_rating,
                                     games, minutes, eligible, stats, computed_at)
            VALUES (:scopeKey, :playerId, :teamId, :position, :formScore, :avgRating,
                    :games, :minutes, :eligible, CAST(:stats AS jsonb), :computedAt)
            """.trimIndent()

        val SELECT_SQL =
            """
            SELECT pf.scope_key, pf.team_core_id, pf.position, pf.form_score, pf.avg_rating, pf.games, pf.minutes,
                   pf.eligible, pf.stats, pf.computed_at,
                   pc.uid AS player_uid, pc.name AS player_name, tc.uid AS team_uid, tc.name AS team_name
            FROM player_form pf
            JOIN player_core pc ON pc.id = pf.player_core_id
            JOIN team_core tc ON tc.id = pf.team_core_id
            """.trimIndent()
    }
}
