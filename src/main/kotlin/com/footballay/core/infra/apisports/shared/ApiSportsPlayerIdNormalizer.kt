package com.footballay.core.infra.apisports.shared

/**
 * ApiSports 응답의 선수 id(`player.id`)를 해석하는 규칙
 *
 * ApiSports는 id를 알 수 없는 선수를 `null` 또는 `0`으로 보냅니다. 0 이하의 id는 "id 없음"(null)으로 봅니다.
 * 0을 그대로 두면 실제 id처럼 취급되어, 같은 선수가 응답 영역마다 다른 키를 가지게 됩니다.
 */
object ApiSportsPlayerIdNormalizer {
    fun normalize(rawId: Long?): Long? = rawId?.takeIf { it > 0 }
}
