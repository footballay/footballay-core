package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.port.SquadPort
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component

/** `team_player_core` 에서 현재 선수단을 읽습니다. (팀, 선수) 유니크가 없어 중복 행이 있을 수 있으므로 DISTINCT 로 거릅니다. */
@Component
class SquadAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : SquadPort {
    override fun findMembers(teamIds: Collection<Long>): List<SquadMember> {
        if (teamIds.isEmpty()) return emptyList()
        return jdbc.query(
            """
            SELECT DISTINCT tp.team_core_id, pc.id AS player_id, pc.uid AS player_uid, pc.name AS player_name
            FROM team_player_core tp
            JOIN player_core pc ON pc.id = tp.player_core_id
            WHERE tp.team_core_id IN (:teamIds)
            """.trimIndent(),
            mapOf("teamIds" to teamIds),
        ) { rs, _ ->
            SquadMember(
                teamId = rs.getLong("team_core_id"),
                playerId = rs.getLong("player_id"),
                playerUid = rs.getString("player_uid"),
                playerName = rs.getString("player_name"),
            )
        }
    }
}
