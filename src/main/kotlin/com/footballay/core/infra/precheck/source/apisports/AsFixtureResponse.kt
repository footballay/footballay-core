package com.footballay.core.infra.precheck.source.apisports

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.JsonNode

/**
 * ApiSports `GET /fixtures?id=` 응답 중 pre-check가 읽는 부분입니다.
 *
 * 기존 공용 DTO를 쓰지 않습니다. 그쪽은 non-null 숫자 필드가 null을 0으로 바꾸고,
 * non-null 문자열 필드에 null이 오면 응답 전체 역직렬화가 실패합니다. 품질 측정에서는 둘 다 왜곡이므로
 * 여기서는 모든 필드를 nullable로 둡니다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AsFixtureResponse(
    /** 정상이면 빈 배열, 에러면 `{"token": "..."}` 같은 객체로 옵니다. */
    val errors: JsonNode? = null,
    val response: List<AsFixture>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AsFixture(
    val fixture: Fixture? = null,
    val teams: Teams? = null,
    val goals: Goals? = null,
    val events: List<Event>? = null,
    val lineups: List<Lineup>? = null,
    val statistics: List<TeamStatistics>? = null,
    val players: List<PlayerStatistics>? = null,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Fixture(
        val id: Long? = null,
        val timestamp: Long? = null,
        val periods: Periods? = null,
        val status: Status? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Periods(
        val first: Long? = null,
        val second: Long? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Status(
        val short: String? = null,
        val elapsed: Int? = null,
        val extra: Int? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Teams(
        val home: Team? = null,
        val away: Team? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Team(
        val id: Long? = null,
        val name: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Goals(
        val home: Int? = null,
        val away: Int? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Event(
        val time: Time? = null,
        val team: Team? = null,
        val player: Player? = null,
        val assist: Player? = null,
        val type: String? = null,
        val detail: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Time(
        val elapsed: Int? = null,
        val extra: Int? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Player(
        val id: Long? = null,
        val name: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Lineup(
        val team: Team? = null,
        val formation: String? = null,
        val startXI: List<LineupEntry>? = null,
        val substitutes: List<LineupEntry>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class LineupEntry(
        val player: LineupPlayer? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class LineupPlayer(
        val id: Long? = null,
        val name: String? = null,
        val number: Int? = null,
        val pos: String? = null,
        val grid: String? = null,
    )

    /** `value`는 숫자, "55%" 같은 문자열, null이 섞여 옵니다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class TeamStatistics(
        val team: Team? = null,
        val statistics: List<StatItem>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class StatItem(
        val type: String? = null,
        val value: JsonNode? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlayerStatistics(
        val team: Team? = null,
        val players: List<PlayerEntry>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlayerEntry(
        val player: Player? = null,
        val statistics: List<PlayerStat>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlayerStat(
        val games: Games? = null,
        val passes: Passes? = null,
        val goals: PlayerGoals? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Games(
        val minutes: Int? = null,
        val rating: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Passes(
        val total: Int? = null,
        val accuracy: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlayerGoals(
        val total: Int? = null,
        val assists: Int? = null,
    )
}
