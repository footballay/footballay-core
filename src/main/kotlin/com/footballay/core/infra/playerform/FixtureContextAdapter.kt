package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.TeamRef
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.sql.ResultSet

/** 경기 uid → 리그·홈·원정. uid 유니크 인덱스와 PK 조인뿐입니다. 리그 시즌이 없는 경기는 찾지 못한 것으로 봅니다. */
@Component
class FixtureContextAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : FixtureContextPort {
    override fun find(fixtureUid: String): FixtureContext? =
        jdbc
            .query(
                """
                SELECT f.uid, f.kickoff, lc.uid AS league_uid,
                       hmt.id AS home_id, hmt.uid AS home_uid, hmt.name AS home_name,
                       awt.id AS away_id, awt.uid AS away_uid, awt.name AS away_name
                FROM fixture_core f
                JOIN league_season_core ls ON ls.id = f.league_season_id
                JOIN league_core lc ON lc.id = ls.league_core_id
                LEFT JOIN team_core hmt ON hmt.id = f.home_team_id
                LEFT JOIN team_core awt ON awt.id = f.away_team_id
                WHERE f.uid = :fixtureUid
                """.trimIndent(),
                mapOf("fixtureUid" to fixtureUid),
            ) { rs, _ ->
                FixtureContext(
                    fixtureUid = rs.getString("uid"),
                    kickoff = rs.getTimestamp("kickoff")?.toInstant(),
                    leagueUid = rs.getString("league_uid"),
                    home = rs.team("home"),
                    away = rs.team("away"),
                )
            }.firstOrNull()

    private fun ResultSet.team(prefix: String): TeamRef? {
        val id = getLong("${prefix}_id")
        if (wasNull()) return null
        return TeamRef(id, getString("${prefix}_uid"), getString("${prefix}_name"))
    }
}
