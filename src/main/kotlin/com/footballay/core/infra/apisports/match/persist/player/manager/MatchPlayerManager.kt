package com.footballay.core.infra.apisports.match.persist.player.manager

import com.footballay.core.infra.apisports.match.persist.player.collector.MatchPlayerDtoCollector
import com.footballay.core.infra.apisports.match.persist.player.planner.MatchPlayerChangePlanner
import com.footballay.core.infra.apisports.match.persist.player.planner.PlannedMatchPlayer
import com.footballay.core.infra.apisports.match.plan.context.MatchEntityBundle
import com.footballay.core.infra.apisports.match.plan.context.MatchPlayerContext
import com.footballay.core.infra.apisports.match.plan.context.MatchPlayerKeyGenerator
import com.footballay.core.infra.apisports.match.plan.dto.MatchLineupPlanDto
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchPlayer
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchTeam
import com.footballay.core.infra.persistence.apisports.entity.live.UniformColor
import com.footballay.core.infra.persistence.apisports.repository.PlayerApiSportsRepository
import com.footballay.core.infra.persistence.apisports.repository.live.ApiSportsMatchPlayerRepository
import com.footballay.core.infra.persistence.apisports.repository.live.ApiSportsMatchPlayerStatisticsRepository
import com.footballay.core.infra.util.UidGenerator
import com.footballay.core.logger
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * PlayerContext 와 Lineup 기반으로 MatchPlayer 를 저장하며, Lineup 의 정보로 MatchTeam 에 정보를 추가합니다
 *
 * [MatchPlayerContext] 를 바탕으로 [ApiSportsMatchPlayer] 저장하고 Lineup을 바탕으로 MatchTeam과 연관관계를 설정합니다.
 * Lineup dto 를 활용해 [ApiSportsMatchTeam] 의 formation, color 도 함께 업데이트 합니다.
 */
@Component
class MatchPlayerManager(
    private val matchPlayerRepository: ApiSportsMatchPlayerRepository,
    private val playerApiSportsRepository: PlayerApiSportsRepository,
    private val uidGenerator: UidGenerator,
    private val playerStatsRepository: ApiSportsMatchPlayerStatisticsRepository,
) {
    private val log = logger()

    /**
     * MatchPlayer를 수집, 계획, 저장합니다.
     *
     * @param playerContext 선수 DTO 컨텍스트
     * @param lineupDto 라인업 정보
     * @param entityBundle 엔티티 번들 (업데이트됨)
     * @return 처리 결과
     */
    @Transactional
    fun processMatchTeamAndPlayers(
        playerContext: MatchPlayerContext,
        lineupDto: MatchLineupPlanDto,
        entityBundle: MatchEntityBundle,
    ): MatchPlayerProcessResult {
        log.info(
            "Starting MatchPlayer processing with Lineup - Context players: {}",
            playerContext.lineupMpDtoMap.size + playerContext.eventMpDtoMap.size + playerContext.statMpDtoMap.size,
        )

        try {
            val collectedDtos = MatchPlayerDtoCollector.collectFrom(playerContext)
            log.info("Collected {} unique players from context", collectedDtos.size)

            // 변경 계획 수립
            val entityKeyMap = MatchPlayerChangePlanner.entitiesToKeyMap(entityBundle.allMatchPlayers.values.toList())
            val playerChangeSet =
                MatchPlayerChangePlanner.planChanges(
                    collectedDtos,
                    entityKeyMap,
                    uidGenerator,
                    entityBundle.homeTeam,
                    entityBundle.awayTeam,
                )
            log.info(
                "Planned changes - Create: {}, Retain: {}, Delete: {}",
                playerChangeSet.createCount,
                playerChangeSet.retainedCount,
                playerChangeSet.deleteCount,
            )

            // planner가 정한 DTO-엔티티 짝. 이후 단계는 이름으로 DTO를 다시 찾지 않고 이 짝을 사용한다
            val plannedPlayers = playerChangeSet.toCreate + playerChangeSet.toRetain

            // Lineup 에 등장하는 선수는 lineup 관련 정보 추가
            enhancePlayersWithLineup(plannedPlayers, lineupDto, entityBundle)
            log.info("Enhanced MatchPlayers: {}, Collected DTOs: {}", plannedPlayers.size, collectedDtos.size)

            // lineup 정보로 MatchTeam formation/color 업데이트
            updateMatchTeamsWithLineup(lineupDto, entityBundle)

            // PlayerApiSports 연결 및 영속 상태 저장
            val savedPlayers = persistChangesWithPlayerApiSports(plannedPlayers, entityBundle)
            log.info(
                "Saved MatchPlayers: {}, Create: {}, Retain: {}, Delete: {}",
                savedPlayers.size,
                playerChangeSet.createCount,
                playerChangeSet.retainedCount,
                playerChangeSet.deleteCount,
            )
            log.info(
                "saved MatchPlayers name : {}",
                savedPlayers.joinToString(separator = ", ") { "${it.name}_${it.id}_(${it.matchPlayerUid})" },
            )

            // EntityBundle 에 MatchPlayer 업데이트
            // saveAll 은 입력 순서대로 결과를 돌려주므로 짝의 순서와 저장 결과의 순서가 같다
            check(savedPlayers.size == plannedPlayers.size) {
                "Saved MatchPlayers count mismatch: saved=${savedPlayers.size}, planned=${plannedPlayers.size}"
            }
            val savedPlayersMap =
                plannedPlayers.zip(savedPlayers).associate { (planned, player) ->
                    // DTO의 apiId를 우선 사용, 없으면 playerApiSports.apiId 사용
                    val apiIdForKey = planned.dto.apiId ?: player.playerApiSports?.apiId

                    val key = MatchPlayerKeyGenerator.generateMatchPlayerKey(apiIdForKey, player.name)

                    // 디버깅 로그 추가
                    if (apiIdForKey == null) {
                        log.warn(
                            "Player has no apiId: name={}, matchPlayerUid={}, playerApiSportsId={}",
                            player.name,
                            player.matchPlayerUid,
                            player.playerApiSports?.id,
                        )
                    }

                    key to player
                }
            entityBundle.allMatchPlayers = savedPlayersMap
            val savedPlayerUids = savedPlayers.map { it.matchPlayerUid }.toSet()
            entityBundle.playerStatsByMatchPlayerUid = entityBundle.playerStatsByMatchPlayerUid.filterKeys(savedPlayerUids::contains)

            log.info("MatchPlayer processing completed - Total saved: {}", savedPlayers.size)
            return MatchPlayerProcessResult(
                totalPlayers = savedPlayers.size,
                createdCount = playerChangeSet.createCount,
                retainedCount = playerChangeSet.retainedCount,
                deletedCount = playerChangeSet.deleteCount,
                savedPlayers = savedPlayers,
            )
        } catch (e: Exception) {
            log.error("Failed to process MatchPlayers", e)
            throw e
        }
    }

    /**
     * Lineup 정보를 MatchPlayer에 적용합니다.
     */
    private fun enhancePlayersWithLineup(
        plannedPlayers: List<PlannedMatchPlayer>,
        lineupDto: MatchLineupPlanDto,
        entityBundle: MatchEntityBundle,
    ) {
        if (lineupDto.isEmpty()) {
            log.info("Lineup is empty, skipping lineup enhancement")
            return
        }

        log.info("Enhancing {} players with lineup information", plannedPlayers.size)

        plannedPlayers.forEach { (dto, player) ->
            if (dto.teamApiId != null) {
                val playerKey = dto.matchPlayerKey

                // 팀별 Lineup 정보 찾기
                val teamLineup =
                    when (dto.teamApiId) {
                        entityBundle.homeTeam?.getTeamApiId() -> lineupDto.home
                        entityBundle.awayTeam?.getTeamApiId() -> lineupDto.away
                        else -> null
                    }

                if (teamLineup != null) {
                    // 선발/후보 구분 (키 재계산 불필요 - 이미 Map의 키로 존재)
                    val isStarter = teamLineup.startMpKeys.contains(playerKey)
                    val isSubstitute = teamLineup.subMpKeys.contains(playerKey)

                    // Lineup 정보 적용
                    player.substitute = !isStarter

                    // DTO에서 추가 정보 가져오기
                    dto.position?.let { player.position = it }
                    dto.grid?.let { player.grid = it }
                    dto.number?.let { player.number = it }

                    log.debug(
                        "Enhanced player: ${player.name} (position: ${player.position}, substitute: ${player.substitute})",
                    )
                }
            }
        }
    }

    /**
     * MatchTeam의 formation과 color를 업데이트합니다.
     */
    private fun updateMatchTeamsWithLineup(
        lineupDto: MatchLineupPlanDto,
        entityBundle: MatchEntityBundle,
    ) {
        if (lineupDto.isEmpty()) {
            log.info("Lineup is empty, skipping MatchTeam updates")
            return
        }

        log.info("Updating MatchTeams with lineup information")

        // Home Team 업데이트
        lineupDto.home?.let { homeLineup ->
            entityBundle.homeTeam?.let { homeTeam ->
                homeTeam.formation = homeLineup.formation
                homeTeam.playerColor = convertToUniformColor(homeLineup.playerColor)
                homeTeam.goalkeeperColor = convertToUniformColor(homeLineup.goalkeeperColor)
                log.info("Updated home team formation: {}", homeLineup.formation)
            }
        }

        // Away Team 업데이트
        lineupDto.away?.let { awayLineup ->
            entityBundle.awayTeam?.let { awayTeam ->
                awayTeam.formation = awayLineup.formation
                awayTeam.playerColor = convertToUniformColor(awayLineup.playerColor)
                awayTeam.goalkeeperColor = convertToUniformColor(awayLineup.goalkeeperColor)
                log.info("Updated away team formation: {}", awayLineup.formation)
            }
        }
    }

    /** Color DTO를 엔티티로 변환 */
    private fun convertToUniformColor(color: MatchLineupPlanDto.Color?): UniformColor? =
        color?.let {
            UniformColor(
                primary = it.primary,
                number = it.number,
                border = it.border,
            )
        }

    /** 변경사항을 데이터베이스에 저장합니다. */
    private fun persistChangesWithPlayerApiSports(
        plannedPlayers: List<PlannedMatchPlayer>,
        entityBundle: MatchEntityBundle,
    ): List<ApiSportsMatchPlayer> {
        val allPlayers = mutableListOf<ApiSportsMatchPlayer>()
        val players = plannedPlayers.map { it.entity }

        // 1. 삭제 처리 (기존 로직 유지)
        val toDelete =
            entityBundle.allMatchPlayers.values.filter { existingPlayer ->
                !players.any { it.matchPlayerUid == existingPlayer.matchPlayerUid }
            }
        if (toDelete.isNotEmpty()) {
            detachEventsFrom(toDelete, entityBundle)
            deleteLoadedStatsOf(toDelete, entityBundle)
            // players는 cascade=ALL이라, 컬렉션에 남아 있으면 flush 시 삭제가 취소된다
            toDelete.forEach { it.matchTeam?.players?.remove(it) }
            matchPlayerRepository.deleteAll(toDelete)
            log.info("Deleted {} MatchPlayers", toDelete.size)
        }

        // 2. 생성 및 업데이트 처리 (PlayerApiSports 연결 포함)
        if (players.isNotEmpty()) {
            // PlayerApiSports 연결
            val connectedPlayers = connectPlayerApiSports(plannedPlayers)

            val savedPlayers = matchPlayerRepository.saveAll(connectedPlayers)
            allPlayers.addAll(savedPlayers)
            log.info("Saved {} MatchPlayers", savedPlayers.size)
        }

        return allPlayers
    }

    /**
     * 삭제 대상 선수를 가리키는 이벤트의 선수, 어시스트 연결을 끊습니다.
     *
     * 이벤트는 이 단계 이후의 이벤트 단계에서 스냅샷 기준으로 다시 연결되거나 삭제됩니다.
     * 그 전까지 이벤트가 삭제된 선수를 가리키고 있으면, 다음 flush(이 단계의 JPQL 조회가 일으키는 auto flush 포함)에서
     * `TransientObjectException`이 발생하고 트랜잭션 전체가 롤백됩니다.
     *
     * 경기의 이벤트는 모두 [MatchEntityBundle.allEvents]에 로드되어 있으므로, DB에 이 선수들을 가리키는 다른 이벤트 행은 없습니다.
     */
    private fun detachEventsFrom(
        toDelete: List<ApiSportsMatchPlayer>,
        entityBundle: MatchEntityBundle,
    ) {
        val deletedUids = toDelete.map { it.matchPlayerUid }.toSet()
        var detached = 0
        entityBundle.allEvents.forEach { event ->
            if (event.player?.matchPlayerUid in deletedUids) {
                event.player = null
                detached++
            }
            if (event.assist?.matchPlayerUid in deletedUids) {
                event.assist = null
                detached++
            }
        }
        if (detached > 0) {
            log.info("Detached {} event references to deleted MatchPlayers", detached)
        }
    }

    /**
     * 삭제 대상 선수의 로드된 PlayerStatistics를 선수보다 먼저 삭제합니다.
     *
     * 선수를 삭제할 때는 영속성 컨텍스트에 선수와의 연관관계가 잔존하지 않도록 모두 제거합니다.
     * - 이벤트 쪽: [detachEventsFrom]에서 연결을 끊습니다.
     * - 팀 쪽: `ApiSportsMatchTeam.players`(cascade=ALL) 컬렉션에서 제거합니다. 남아 있으면 flush 시 삭제가 취소됩니다.
     * - 통계 쪽: 선수를 참조하는 통계 엔티티를 삭제합니다. 남아 있으면 flush 시 `TransientObjectException`이 발생합니다.
     *
     * 로드되지 않은 통계 행은 DB FK의 `ON DELETE CASCADE`(V14)가 처리합니다.
     */
    private fun deleteLoadedStatsOf(
        toDelete: List<ApiSportsMatchPlayer>,
        entityBundle: MatchEntityBundle,
    ) {
        val statsToDelete = toDelete.mapNotNull { entityBundle.playerStatsByMatchPlayerUid[it.matchPlayerUid] }
        if (statsToDelete.isNotEmpty()) {
            playerStatsRepository.deleteAll(statsToDelete)
            log.info("Deleted {} PlayerStatistics of deleted MatchPlayers", statsToDelete.size)
        }
    }

    /** PlayerApiSports를 배치 조회하여 연결합니다. (N+1 방지) */
    private fun connectPlayerApiSports(plannedPlayers: List<PlannedMatchPlayer>): List<ApiSportsMatchPlayer> {
        // 1. 필요한 apiId들을 수집
        val apiIds = plannedPlayers.mapNotNull { it.dto.apiId }.distinct()

        // 2. 일괄 조회로 PlayerApiSports 가져오기
        val playerApiSportsMap =
            if (apiIds.isNotEmpty()) {
                try {
                    playerApiSportsRepository
                        .findPlayerApiSportsByApiIdsWithPlayerCore(apiIds)
                        .associateBy { it.apiId ?: -1L }
                } catch (e: Exception) {
                    log.warn("Failed to batch find PlayerApiSports for apiIds: {}", apiIds, e)
                    emptyMap()
                }
            } else {
                emptyMap()
            }

        // 3. 각 플레이어에 PlayerApiSports 연결 (planner가 매칭한 DTO의 apiId 사용)
        return plannedPlayers.map { (dto, player) ->
            if (player.playerApiSports == null && dto.apiId != null) {
                val playerApiSports = playerApiSportsMap[dto.apiId]
                player.playerApiSports = playerApiSports
                if (playerApiSports != null) {
                    log.debug("Connected PlayerApiSports for player: {} (apiId: {})", player.name, dto.apiId)
                } else {
                    log.debug("No PlayerApiSports found for player: {} (apiId: {})", player.name, dto.apiId)
                }
            }

            player
        }
    }
}

/**
 * MatchPlayer 처리 결과
 */
data class MatchPlayerProcessResult(
    val totalPlayers: Int,
    val createdCount: Int,
    val retainedCount: Int,
    val deletedCount: Int,
    val savedPlayers: List<ApiSportsMatchPlayer>,
) {
    companion object {
        fun empty(): MatchPlayerProcessResult = MatchPlayerProcessResult(0, 0, 0, 0, emptyList())
    }
}
