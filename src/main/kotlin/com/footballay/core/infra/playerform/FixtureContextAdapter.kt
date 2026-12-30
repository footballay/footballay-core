package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.sql.ResultSet

/** 경기 uid → 홈·원정. uid 유니크 인덱스와 PK 조인뿐입니다. */
@Component
class FixtureContextAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : FixtureContextPort {
    override fun find(fixtureUid: String): FixtureContext? =
        jdbc
            .query(
                """
                SELECT f.uid, f.kickoff,
                       hmt.id AS home_id, hmt.uid AS home_uid, hmt.name AS home_name,
                       awt.id AS away_id, awt.uid AS away_uid, awt.name AS away_name
                FROM fixture_core f
                LEFT JOIN team_core hmt ON hmt.id = f.home_team_id
                LEFT JOIN team_core awt ON awt.id = f.away_team_id
                WHERE f.uid = :fixtureUid
                """.trimIndent(),
                mapOf("fixtureUid" to fixtureUid),
            ) { rs, _ ->
                FixtureContext(
                    fixtureUid = rs.getString("uid"),
                    kickoff = rs.getTimestamp("kickoff")?.toInstant(),
                    home = rs.team("home"),
                    away = rs.team("away"),
                )
            }.firstOrNull()

    private fun ResultSet.team(prefix: String): CoreRef? {
        val id = getLong("${prefix}_id")
        if (wasNull()) return null
        return CoreRef(id, getString("${prefix}_uid"), getString("${prefix}_name"))
    }
}
