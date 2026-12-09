package com.footballay.core.infra.core

/**
 * 팀 소속(team_player_core) 변경 계획을 계산하는 순수 함수
 *
 * 기존 소속 선수와 새로 받은 명단을 PlayerCore id 집합으로 비교합니다.
 * 실제로 [TeamMembershipPlan.absent]를 삭제할지는 [TeamMembershipSyncMode]가 결정합니다.
 */
object TeamMembershipPlanner {
    fun plan(
        existingPlayerIds: Set<Long>,
        incomingPlayerIds: Set<Long>,
    ): TeamMembershipPlan =
        TeamMembershipPlan(
            toAdd = incomingPlayerIds - existingPlayerIds,
            absent = existingPlayerIds - incomingPlayerIds,
        )
}

/**
 * @property toAdd 명단에 있지만 아직 소속이 아닌 선수 (추가 대상)
 * @property absent 소속이지만 명단에 없는 선수 ([TeamMembershipSyncMode.REPLACE]일 때 제거 대상)
 */
data class TeamMembershipPlan(
    val toAdd: Set<Long>,
    val absent: Set<Long>,
)
