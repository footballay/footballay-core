package com.footballay.core.infra.apisports.shared

import org.slf4j.LoggerFactory

/**
 * ApiSports 선수 포지션 표기 정책
 *
 * ApiSports는 엔드포인트마다 포지션 표기가 다르고 공식 enum도 없습니다.
 * - 스쿼드 응답 `position`: `Goalkeeper` / `Defender` / `Midfielder` / `Attacker`
 * - 경기 응답 라인업 `pos`, 선수 통계 `games.position`: `G` / `D` / `M` / `F`
 *
 * 저장값은 코드베이스가 이미 쓰는 한 글자 체계(`G/D/M/F`)로 통일합니다.
 * position으로 들어온 값은 출처와 상관없이 [normalize]를 거치면 저장할 형태로 나옵니다.
 *
 * | 입력 | 결과 |
 * |---|---|
 * | `Goalkeeper` / `Defender` / `Midfielder` / `Attacker` | `G` / `D` / `M` / `F` |
 * | `G` / `D` / `M` / `F` | 대문자 그대로 |
 * | `null`, 빈 값, 공백 | `null` |
 * | 그 외 | 원본 그대로 (warn 로그) |
 *
 * 비교는 앞뒤 공백을 제거하고 대소문자를 무시합니다.
 * 기존 저장값은 Flyway `V17__normalize_player_position.sql`이 같은 규칙으로 정규화합니다.
 *
 * @see <a href="https://github.com/footballay/footballay-core/issues/71">#71</a>
 */
object ApiSportsPlayerPositionPolicy {
    private val log = LoggerFactory.getLogger(ApiSportsPlayerPositionPolicy::class.java)

    private val KNOWN_POSITIONS: Map<String, String> =
        mapOf(
            "GOALKEEPER" to "G",
            "DEFENDER" to "D",
            "MIDFIELDER" to "M",
            "ATTACKER" to "F",
            "G" to "G",
            "D" to "D",
            "M" to "M",
            "F" to "F",
        )

    fun normalize(position: String?): String? {
        if (position.isNullOrBlank()) return null

        val normalized = KNOWN_POSITIONS[position.trim().uppercase()]
        if (normalized == null) {
            log.warn("Unknown ApiSports player position, stored as is: '{}'", position)
            return position
        }
        return normalized
    }
}
