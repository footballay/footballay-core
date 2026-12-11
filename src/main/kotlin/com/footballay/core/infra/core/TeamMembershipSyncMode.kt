package com.footballay.core.infra.core

/**
 * 받은 선수 명단으로 팀 소속(team_player_core)을 어떻게 갱신할지 정합니다.
 *
 * 명단이 어디서 왔는지(어떤 provider의 어떤 요청인지)는 core가 알 필요가 없습니다.
 * 명단을 얼마나 믿을지는 provider 쪽 진입점이 판단하고, core에는 이 모드만 넘깁니다.
 */
enum class TeamMembershipSyncMode {
    /** 명단이 팀 소속 전체입니다. 명단에 없는 기존 소속은 제거합니다. */
    REPLACE,

    /** 명단은 소속의 일부입니다. 소속이 아닌 선수는 추가하고, 명단에 없는 기존 소속은 그대로 둡니다. */
    ADD_ONLY,
}
