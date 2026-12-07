package com.footballay.core.infra.core

import com.footballay.core.infra.persistence.core.entity.PlayerCore
import com.footballay.core.infra.persistence.core.entity.TeamCore

/**
 * Team-Player 다대다 관계 관리를 위한 서비스 인터페이스
 *
 * TeamCore와 PlayerCore 간의 연관관계를 효율적으로 관리합니다.
 */
interface TeamPlayerCoreSyncService {
    /**
     * TeamCore와 PlayerCore 간의 연관관계를 생성합니다.
     *
     * @param teamCore TeamCore 엔티티
     * @param playerCore PlayerCore 엔티티
     */
    fun createTeamPlayerRelationship(
        teamCore: TeamCore,
        playerCore: PlayerCore,
    )

    /**
     * 받은 선수 명단을 기준으로 팀 소속을 갱신합니다.
     *
     * - 명단에 있는데 소속이 아닌 선수는 항상 추가합니다.
     * - 소속인데 명단에 없는 선수는 [PlayerSyncSource.removesAbsentMembers]가 true일 때만 제거합니다.
     *
     * @param teamCore TeamCore 엔티티 (영속 상태)
     * @param playerCores 명단의 PlayerCore 엔티티 목록 (영속 상태)
     * @param source 명단의 출처
     */
    fun updateTeamPlayerRelationships(
        teamCore: TeamCore,
        playerCores: List<PlayerCore>,
        source: PlayerSyncSource,
    )

    /**
     * 팀에서 선수를 제거합니다.
     *
     * @param teamId 팀 ID
     * @param playerId 선수 ID
     */
    fun removePlayerFromTeam(
        teamId: Long,
        playerId: Long,
    )
}
