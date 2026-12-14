package com.footballay.core.infra.precheck.source.sportmonks

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Sportmonks `GET /football/schedules/seasons/{seasonId}` 응답입니다.
 * stage → round → fixture 구조이고, 컵 대회처럼 round가 없으면 stage 바로 아래에 fixture가 옵니다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SmScheduleResponse(
    val data: List<Stage>? = null,
    @JsonProperty("rate_limit") val rateLimit: SmRateLimit? = null,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Stage(
        val rounds: List<Round>? = null,
        val fixtures: List<ScheduleFixture>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Round(
        val fixtures: List<ScheduleFixture>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ScheduleFixture(
        val id: Long,
        @JsonProperty("starting_at_timestamp") val startingAtTimestamp: Long? = null,
        val participants: List<SmParticipant>? = null,
    )

    fun allFixtures(): List<ScheduleFixture> =
        data.orEmpty().flatMap { stage ->
            stage.fixtures.orEmpty() + stage.rounds.orEmpty().flatMap { it.fixtures.orEmpty() }
        }
}
