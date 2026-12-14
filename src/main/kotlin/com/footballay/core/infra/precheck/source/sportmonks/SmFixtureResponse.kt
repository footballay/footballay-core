package com.footballay.core.infra.precheck.source.sportmonks

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode

/**
 * Sportmonks `GET /football/fixtures/{id}` 응답 중 pre-check가 읽는 부분입니다.
 * include하지 않은 섹션은 키가 없으므로 null로 남습니다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SmFixtureResponse(
    val data: SmFixture?,
    @JsonProperty("rate_limit") val rateLimit: SmRateLimit?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmRateLimit(
    @JsonProperty("resets_in_seconds") val resetsInSeconds: Int?,
    val remaining: Int?,
    @JsonProperty("requested_entity") val requestedEntity: String?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmErrorResponse(
    val message: String?,
    val code: Int?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmFixture(
    val id: Long,
    @JsonProperty("state_id") val stateId: Int?,
    @JsonProperty("starting_at_timestamp") val startingAtTimestamp: Long?,
    val participants: List<SmParticipant>? = null,
    val scores: List<SmScore>? = null,
    val periods: List<SmPeriod>? = null,
    val events: List<SmEvent>? = null,
    val lineups: List<SmLineup>? = null,
    val statistics: List<SmTeamStatistic>? = null,
    val metadata: List<SmMetadata>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmParticipant(
    val id: Long,
    val name: String?,
    val meta: Meta?,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Meta(
        val location: String?,
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmScore(
    @JsonProperty("type_id") val typeId: Int,
    @JsonProperty("participant_id") val participantId: Long?,
    val score: Score?,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Score(
        val goals: Int?,
        val participant: String?,
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmPeriod(
    @JsonProperty("type_id") val typeId: Int,
    val started: Long?,
    val ended: Long?,
    val ticking: Boolean?,
    val minutes: Int?,
    @JsonProperty("sort_order") val sortOrder: Int?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmEvent(
    val id: Long?,
    @JsonProperty("participant_id") val participantId: Long?,
    @JsonProperty("type_id") val typeId: Int?,
    @JsonProperty("player_id") val playerId: Long?,
    @JsonProperty("player_name") val playerName: String?,
    @JsonProperty("related_player_id") val relatedPlayerId: Long?,
    @JsonProperty("related_player_name") val relatedPlayerName: String?,
    val minute: Int?,
    @JsonProperty("extra_minute") val extraMinute: Int?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmLineup(
    @JsonProperty("player_id") val playerId: Long?,
    @JsonProperty("team_id") val teamId: Long?,
    @JsonProperty("position_id") val positionId: Int?,
    @JsonProperty("formation_field") val formationField: String?,
    @JsonProperty("type_id") val typeId: Int?,
    @JsonProperty("player_name") val playerName: String?,
    @JsonProperty("jersey_number") val jerseyNumber: Int?,
    val details: List<SmDetail>? = null,
)

/** `data.value`는 숫자 또는 객체(예: 172863 RATING_BREAKDOWN)라 JsonNode로 받습니다. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SmDetail(
    @JsonProperty("type_id") val typeId: Int,
    val data: SmValue?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmTeamStatistic(
    @JsonProperty("type_id") val typeId: Int,
    @JsonProperty("participant_id") val participantId: Long?,
    val data: SmValue?,
    val location: String?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmValue(
    val value: JsonNode?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SmMetadata(
    @JsonProperty("type_id") val typeId: Int,
    val values: JsonNode?,
)
