package com.footballay.core.infra.core

/**
 * 선수 동기화 요청의 데이터 출처
 *
 * 두 경로의 차이는 "받은 선수 명단을 어떻게 믿느냐"입니다.
 * 동작 플래그 대신 출처를 넘기고, 출처별 정책은 이 enum에 둡니다.
 *
 * | 출처 | 명단의 의미 | 명단에 없는 소속 선수를 뺌 |
 * |---|---|---|
 * | [SQUAD] | 팀 전체 스쿼드라는 주장 | 뺌 |
 * | [MATCH_LINEUP] | 이 경기에 이 팀으로 나왔다는 부분 증거 | 빼지 않음 |
 *
 * ## Provider 위계와 소속 삭제 규약
 *
 * 현재 provider는 ApiSports 하나이며 primary로 간주한다.
 * primary 판별 로직은 아직 코드에 없다.
 *
 * - Primary: [SQUAD] 명단에 없는 소속을 끊는다.
 *   어떤 provider와도 연결되지 않은 Core(Orphan Core, 예: admin 수동 생성)도 대상이다.
 * - Non-primary (향후 도입 시): provider 자신과 연결된 Core의 소속만 수정·삭제할 수 있다.
 *   자기와 연결되지 않은 Core는 건드리지 않는다.
 *
 * 두 번째 provider를 도입할 때 이 규약에 따라 로직을 분기해야 한다.
 *
 * @property removesAbsentMembers 명단에 없는 기존 소속 선수를 팀에서 제거할지 여부
 */
enum class PlayerSyncSource(
    val removesAbsentMembers: Boolean,
) {
    /** ApiSports squad 엔드포인트 (admin 스쿼드 동기화) */
    SQUAD(removesAbsentMembers = true),

    /** 경기 출전 명단 (라이브 매치 수집 전 선수 사전 동기화) */
    MATCH_LINEUP(removesAbsentMembers = false),
}
