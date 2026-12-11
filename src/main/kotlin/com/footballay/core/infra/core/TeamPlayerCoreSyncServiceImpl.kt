package com.footballay.core.infra.core

import com.footballay.core.infra.persistence.core.entity.PlayerCore
import com.footballay.core.infra.persistence.core.entity.TeamCore
import com.footballay.core.infra.persistence.core.entity.TeamPlayerCore
import com.footballay.core.infra.persistence.core.repository.TeamPlayerCoreRepository
import com.footballay.core.logger
import jakarta.transaction.Transactional
import org.springframework.stereotype.Service

@Service
class TeamPlayerCoreSyncServiceImpl(
    private val teamPlayerCoreRepository: TeamPlayerCoreRepository,
) : TeamPlayerCoreSyncService {
    private val log = logger()

    @Transactional
    override fun updateTeamPlayerRelationships(
        teamCore: TeamCore,
        playerCores: List<PlayerCore>,
        mode: TeamMembershipSyncMode,
    ) {
        val teamId = teamCore.id ?: throw IllegalStateException("TeamCore must have an ID")

        val incomingPlayers = playerCores.filter { it.id != null }.associateBy { it.id!! }
        val existingRelationships = teamPlayerCoreRepository.findByTeamId(teamId)
        val existingByPlayerId =
            existingRelationships
                .filter { it.player?.id != null }
                .associateBy { it.player!!.id!! }

        val plan = TeamMembershipPlanner.plan(existingByPlayerId.keys, incomingPlayers.keys)

        if (plan.toAdd.isNotEmpty()) {
            val newRelationships =
                plan.toAdd.map { playerId ->
                    TeamPlayerCore(team = teamCore, player = incomingPlayers.getValue(playerId))
                }
            teamPlayerCoreRepository.saveAll(newRelationships)
            log.info("Added ${plan.toAdd.size} players to team: teamId=$teamId, mode=$mode, playerIds=${plan.toAdd}")
        }

        if (plan.absent.isEmpty()) return

        // 삭제 범위는 TeamPlayerCoreSyncService KDoc의 "Provider 위계와 소속 삭제 규약"을 따른다 (현재: primary 기준).
        if (mode == TeamMembershipSyncMode.REPLACE) {
            teamPlayerCoreRepository.deleteAll(plan.absent.map { existingByPlayerId.getValue(it) })
            log.info(
                "Removed ${plan.absent.size} players from team: teamId=$teamId, mode=$mode, playerIds=${plan.absent}",
            )
        } else {
            log.debug(
                "Kept ${plan.absent.size} members absent from list: teamId=$teamId, mode=$mode, playerIds=${plan.absent}",
            )
        }
    }

    @Transactional
    override fun removePlayerFromTeam(
        teamId: Long,
        playerId: Long,
    ) {
        val relationships = teamPlayerCoreRepository.findByTeamIdAndPlayerId(teamId, playerId)
        if (relationships.isNotEmpty()) {
            teamPlayerCoreRepository.deleteAll(relationships)
            log.info("Removed player from team: teamId=$teamId, playerId=$playerId")
        } else {
            log.info("Team-player relationship not found for deletion: teamId=$teamId, playerId=$playerId")
        }
    }
}
