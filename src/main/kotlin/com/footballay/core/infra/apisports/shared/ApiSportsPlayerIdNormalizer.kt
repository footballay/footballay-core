package com.footballay.core.infra.apisports.shared

/**
 * ApiSports 응답의 선수 id(`player.id`)를 해석하는 규칙
 *
 * ApiSports는 id를 알 수 없는 선수를 응답마다 다르게 표현합니다.
 * 관찰된 경향은 라인업과 이벤트는 `id: null`, 통계(players)는 `id: 0` 입니다.
 * 다만 반대로 오지 않는다는 근거는 없으므로, 응답에서 선수 id를 읽는 모든 곳에서 이 규칙을 적용합니다.
 *
 * **규칙:** 0 이하의 id는 "id 없음"으로 보고 null로 바꿉니다.
 * - 0: id 없는 선수의 실제 표현으로 관찰됨 (예: fixture 1489379 Darwin Núñez, 1557439 Callum Latif Olusesi)
 * - 음수: ApiSports 문서상 유효한 선수 id가 아니므로 같은 방식으로 처리
 *
 * 왜 null인가:
 * - 선수 id는 `Long?` 이고, 코드 전체가 "id 없음"을 null로 판단합니다 (예: `MatchPlayerKeyGenerator`).
 * - 0을 그대로 두면 실제 id처럼 취급되어, 같은 선수가 라인업(`null` → 이름 키)과 통계(`0` → `mp_id_0`)에서
 *   서로 다른 키를 가지게 됩니다. 그 결과 동기화할 때마다 MatchPlayer가 새로 생성되었습니다 (#29).
 * - 반대로 null을 0으로 바꾸면 id 없는 선수가 모두 `mp_id_0` 하나로 합쳐집니다.
 *
 * 응답 원본(`ApiSportsFixtureSingle`)은 그대로 두고, 원본을 내부 DTO로 옮기는 지점에서 적용합니다.
 */
object ApiSportsPlayerIdNormalizer {
    /**
     * @param rawId 응답의 `player.id` 원본 값
     * @return 유효한 선수 id, 또는 id가 없으면 null
     */
    fun normalize(rawId: Long?): Long? = rawId?.takeIf { it > 0 }
}
