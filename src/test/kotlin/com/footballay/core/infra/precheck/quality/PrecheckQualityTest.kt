package com.footballay.core.infra.precheck.quality

import com.footballay.core.config.JacksonConfig
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant

class PrecheckQualityTest {
    private val report = PrecheckReportFixture.report()
    private val objectMapper = JacksonConfig().objectMapper()

    @Test
    @DisplayName("headline은 리포트의 라인업 리드, 라이브 시각 차이, 수렴, 커버리지, 이슈, API 값을 옮긴다")
    fun headline() {
        val headline = PrecheckQuality.headline(report)

        assertThat(headline.finalScore).isEqualTo(Sides("1-0", "1-0"))
        assertThat(headline.scoreAgreed).isTrue()
        assertThat(headline.lineupLeadMinutes).isEqualTo(Sides(65L, 25L))
        assertThat(
            headline.liveDiffSeconds,
        ).isEqualTo(LiveDiff(inPlay = 30, halfTime = null, secondHalf = null, finished = 30))
        assertThat(headline.convergenceMinutes).isEqualTo(Sides(0L, 30L))
        assertThat(headline.statCoverageAtFinish.sm!!).isCloseTo(2.0 / 12, within(1e-9))
        assertThat(headline.statCoverageAtFinish.apiSports!!).isCloseTo(3.0 / 12, within(1e-9))
        assertThat(
            headline.issues,
        ).isEqualTo(IssueCounts(0, 0, 0, 0, smScoreEventMismatch = false, asScoreEventMismatch = false))
        assertThat(
            headline.api,
        ).isEqualTo(ApiFigures(smP95Ms = 400, asP95Ms = 300, smErrors = 0, asErrors = 0, smMinRateLimit = 150))
    }

    @Test
    @DisplayName("quality 배열은 경기마다 한 행이고, 경기 정보와 값이 한 객체에 펼쳐지며 provider 키는 sm, as다")
    fun chartRows() {
        val first = MatchRef(1L, PrecheckReportFixture.kickoff, "Hull City–Tottenham")
        val second = MatchRef(2L, Instant.parse("2026-12-21T15:00:00Z"), "Arsenal–Chelsea")
        val excluded = mapOf("NOT_PLAYED" to 1, "NO_REPORT" to 0)

        val data =
            PrecheckQuality.assemble(
                null,
                null,
                listOf(QualityMatch(first, report), QualityMatch(second, report)),
                excluded,
            )
        val json = objectMapper.readTree(objectMapper.writeValueAsString(data))

        assertThat(json["matchCount"].asInt()).isEqualTo(2)
        assertThat(json["excluded"]["NOT_PLAYED"].asInt()).isEqualTo(1)
        val lineup = json["lineupLeadMinutes"]
        assertThat(lineup.map { it["targetId"].asLong() }).containsExactly(1L, 2L)
        assertThat(
            lineup[0].fieldNames().asSequence().toList(),
        ).containsExactlyInAnyOrder("targetId", "kickoffAt", "label", "sm", "as")
        assertThat(lineup[0]["label"].asText()).isEqualTo("Hull City–Tottenham")
        assertThat(lineup[0]["kickoffAt"].asText()).isEqualTo("2026-12-14T20:00:00Z")
        assertThat(lineup[0]["sm"].asLong()).isEqualTo(65)
        assertThat(lineup[0]["as"].asLong()).isEqualTo(25)
        assertThat(json["liveDiffSeconds"][0]["inPlay"].asLong()).isEqualTo(30)
        assertThat(json["liveDiffSeconds"][0]["halfTime"].isNull).isTrue()
        assertThat(json["issues"][0]["asOnlyRegressions"].asInt()).isEqualTo(0)
        assertThat(json["api"][1]["smMinRateLimit"].asInt()).isEqualTo(150)

        // 시작 스코어(0-0)는 골이 아니므로 빠지고, 경기마다 골 하나씩 남습니다.
        val goals = json["scoreChangeDiffSeconds"]
        assertThat(goals.map { it["targetId"].asLong() to it["score"].asText() }).containsExactly(
            1L to "1-0",
            2L to "1-0",
        )
        assertThat(goals[0]["diffSeconds"].asLong()).isEqualTo(90)

        val availability = data.statAvailability.associateBy { it.stat }
        assertThat(availability.keys).containsExactlyElementsOf(CanonicalMetric.entries.map { it.name })
        assertThat(availability.getValue("CORNERS")).isEqualTo(StatAvailability("CORNERS", 2, 2))
        assertThat(availability.getValue("SHOTS_TOTAL")).isEqualTo(StatAvailability("SHOTS_TOTAL", 0, 2))
        assertThat(availability.getValue("FOULS")).isEqualTo(StatAvailability("FOULS", 0, 0))
    }
}
