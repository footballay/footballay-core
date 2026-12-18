package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.metric.ShotsMetric
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.port.FormSource
import com.footballay.core.domain.playerform.port.FormSourcePort
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.PlayerFormView
import com.footballay.core.domain.playerform.rule.BrokenTeamStatsRule
import com.footballay.core.domain.playerform.rule.MissingRatingsRule
import com.footballay.core.domain.playerform.rule.ProvisionalMatchRule
import com.footballay.core.domain.playerform.rule.RecentlyActiveTeamSelector
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class PlayerFormRefresherTest {
    private val now = Instant.parse("2026-10-20T00:00:00Z")
    private val source = FakeSource()
    private val store = FakeStore()

    private fun refresher(settings: PlayerFormSettings = PlayerFormSettings(minPlayersForPrior = 3)) =
        PlayerFormRefresher(
            source = source,
            store = store,
            rules = listOf(ProvisionalMatchRule(), MissingRatingsRule(), BrokenTeamStatsRule()),
            teamSelector = RecentlyActiveTeamSelector(),
            metrics = listOf(ShotsMetric()),
            settings = settings,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

    private fun app(
        fixture: Long,
        daysAgo: Long,
        team: Long,
        player: Long,
        rating: Double? = 7.0,
        teamPasses: Int? = 400,
        teamStatsPresent: Boolean = true,
        minutes: Int = 90,
    ) = FormAppearance(
        fixtureId = fixture,
        kickoff = now.minus(daysAgo, ChronoUnit.DAYS),
        teamId = team,
        playerId = player,
        position = "M",
        minutes = minutes,
        rating = rating,
        teamStatsPresent = teamStatsPresent,
        teamPasses = teamPasses,
    )

    @Test
    @DisplayName("가채점·깨진 경기·오래 안 뛴 팀·중복 행을 빼고 계산해 저장한다")
    fun excludesAndSaves() {
        source.rows =
            listOf(
                app(1, 10, 1, 11),
                app(1, 10, 1, 12),
                app(1, 10, 1, 12, minutes = 30),
                // 킥오프 12시간 전: 가채점
                FormAppearance(2, now.minus(12, ChronoUnit.HOURS), 1, 11, "M", 90, 9.0, teamPasses = 400),
                // 평점 전부 없음
                app(3, 5, 1, 11, rating = null),
                // 팀 통계 패스 0
                app(4, 6, 1, 11, teamPasses = 0),
                // 팀 통계 없음
                app(5, 7, 1, 11, teamStatsPresent = false),
                // 60일 전에만 뛴 팀
                app(6, 60, 2, 21),
            )

        val result = refresher().refresh("league-1")

        val report = (result as DomainResult.Success).value
        assertThat(report.saved).isTrue()
        assertThat(report.scopeKey).isEqualTo("LEAGUE:league-1")
        assertThat(report.duplicateRows).isEqualTo(1)
        assertThat(report.staleTeams).isEqualTo(1)
        assertThat(report.excludedTeamMatches)
            .containsEntry("PROVISIONAL", 1)
            .containsEntry("NO_RATINGS", 1)
            .containsEntry("BROKEN_TEAM_STATS", 2)
        assertThat(report.unlinkedRows).isEqualTo(3)
        assertThat(store.saved.getValue("LEAGUE:league-1").map { it.playerId }).containsExactlyInAnyOrder(11L, 12L)
        assertThat(store.saved.getValue("LEAGUE:league-1").first { it.playerId == 12L }.minutes).isEqualTo(90)
    }

    @Test
    @DisplayName("미리보기는 바꾼 기준으로 계산만 하고 저장하지 않는다")
    fun previewDoesNotSave() {
        source.rows = listOf(app(1, 10, 1, 11, minutes = 15), app(2, 3, 1, 11, minutes = 15))

        val preview =
            (
                refresher().preview(
                    "league-1",
                    FormSettingsOverride(minMinutes = 10),
                ) as DomainResult.Success
            ).value

        assertThat(preview.report.saved).isFalse()
        assertThat(preview.forms.single().eligible).isTrue()
        assertThat(store.saved).isEmpty()
    }

    @Test
    @DisplayName("같은 리그를 다른 곳에서 교체 중이면 실패로 돌려준다")
    fun failsWhenLocked() {
        source.rows = listOf(app(1, 10, 1, 11))
        store.locked = true

        val result = refresher().refresh("league-1")

        assertThat((result as DomainResult.Fail).error).isInstanceOf(DomainFail.Validation::class.java)
    }

    @Test
    @DisplayName("현재 시즌이 없으면 NotFound")
    fun notFoundWithoutCurrentSeason() {
        source.seasonId = null

        val result = refresher().refresh("league-1")

        assertThat((result as DomainResult.Fail).error).isInstanceOf(DomainFail.NotFound::class.java)
    }

    private class FakeSource : FormSourcePort {
        var seasonId: Long? = 1L
        var rows: List<FormAppearance> = emptyList()

        override fun findCurrentSeasonId(leagueUid: String) = seasonId

        override fun findRefreshTargetLeagueUids() = listOf("league-1")

        override fun load(
            leagueSeasonId: Long,
            kickoffBefore: Instant,
        ) = FormSource(rows, unlinkedRows = 3)
    }

    private class FakeStore : PlayerFormStore {
        var locked = false
        val saved = mutableMapOf<String, List<PlayerForm>>()

        override fun replace(
            scopeKey: String,
            forms: List<PlayerForm>,
            computedAt: Instant,
        ): Boolean {
            if (locked) return false
            saved[scopeKey] = forms
            return true
        }

        override fun findByTeams(
            scopeKey: String,
            teamIds: Collection<Long>,
        ): List<PlayerFormView> = emptyList()

        override fun findByPlayerUids(playerUids: Collection<String>): List<PlayerFormView> = emptyList()
    }
}
