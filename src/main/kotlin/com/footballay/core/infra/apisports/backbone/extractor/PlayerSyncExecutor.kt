package com.footballay.core.infra.apisports.backbone.extractor

import com.footballay.core.infra.apisports.backbone.sync.player.PlayerApiSportsCreateDto
import com.footballay.core.infra.apisports.backbone.sync.player.PlayerApiSportsSyncer
import org.springframework.stereotype.Component

@Component
class PlayerSyncExecutor(
    private val playerApiSportsSyncer: PlayerApiSportsSyncer,
) {
    fun syncPlayersByTeam(playersByTeam: Map<Long, List<PlayerApiSportsCreateDto>>) {
        playersByTeam.forEach { (teamId, dtos) -> playerApiSportsSyncer.syncMatchPlayersOfTeam(teamId, dtos) }
    }
}
