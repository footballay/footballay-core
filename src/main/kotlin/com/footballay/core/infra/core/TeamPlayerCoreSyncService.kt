package com.footballay.core.infra.core

import com.footballay.core.infra.persistence.core.entity.PlayerCore
import com.footballay.core.infra.persistence.core.entity.TeamCore

/**
 * Team-Player 다대다 관계 관리를 위한 서비스 인터페이스
 *
 * TeamCore와 PlayerCore 간의 연관관계를 효율적으로 관리합니다.
 *
 * ## Provider 위계와 소속 삭제 규약
 *
 * 현재 provider는 ApiSports 하나이며 primary로 간주한다.
 * primary 판별 로직은 아직 코드에 없다.
 *
 * - Primary: [TeamMembershipSyncMode.REPLACE]로 명단에 없는 소속을 끊는다.
 *   어떤 provider와도 연결되지 않은 Core(Orphan Core, 예: admin 수동 생성)도 대상이다.
 * - Non-primary (향후 도입 시): provider 자신과 연결된 Core의 소속만 수정·삭제할 수 있다.
 *   자기와 연결되지 않은 Core는 건드리지 않는다.
 *
 * 두 번째 provider를 도입할 때 이 규약에 따라 로직을 분기해야 한다.
 */
interface TeamPlayerCoreSyncService {
    /**
     * 받은 선수 명단을 기준으로 팀 소속을 갱신합니다.
     *
     * - 명단에 있는데 소속이 아닌 선수는 항상 추가합니다.
     * - 소속인데 명단에 없는 선수는 [mode]가 [TeamMembershipSyncMode.REPLACE]일 때만 제거합니다.
     *
     * @param teamCore TeamCore 엔티티 (영속 상태)
     * @param playerCores 명단의 PlayerCore 엔티티 목록 (영속 상태)
     * @param mode 소속 갱신 방식
     */
    fun updateTeamPlayerRelationships(
        teamCore: TeamCore,
        playerCores: List<PlayerCore>,
        mode: TeamMembershipSyncMode,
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
