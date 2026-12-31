package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormChanges
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.port.FormSource
import com.footballay.core.domain.playerform.port.FormSourcePort
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.StoredForm
import com.footballay.core.domain.playerform.rule.BrokenTeamStatsRule
import com.footballay.core.domain.playerform.rule.MissingRatingsRule
import com.footballay.core.domain.playerform.rule.ProvisionalMatchRule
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
    private val refresher =
        PlayerFormRefresher(
            source = source,
            store = store,
            rules = listOf(ProvisionalMatchRule(), MissingRatingsRule(), BrokenTeamStatsRule()),
            settings = PlayerFormSettings(),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

    private fun app(
        fixture: Long,
        hoursAgo: Long,
        player: Long,
        rating: Double? = 7.0,
        teamPasses: Int? = 400,
        teamStatsPresent: Boolean = true,
        minutes: Int = 90,
    ) = FormAppearance(
        fixtureId = fixture,
        kickoff = now.minus(hoursAgo, ChronoUnit.HOURS),
        leagueId = 1,
        teamId = 1,
        playerId = player,
        position = "M",
        minutes = minutes,
        rating = rating,
        teamStatsPresent = teamStatsPresent,
        teamPasses = teamPasses,
    )

    @Test
    @DisplayName("24시간이 안 지난 경기·깨진 경기·중복 행을 빼고 계산해 저장한다")
    fun excludesAndSaves() {
        source.rows =
            listOf(
                app(1, 240, 11),
                app(1, 240, 12),
                app(1, 240, 12, minutes = 30),
                app(2, 23, 11, rating = 9.0),
                app(3, 24, 11),
                app(4, 120, 11, rating = null),
                app(5, 144, 11, teamPasses = 0),
                app(6, 168, 11, teamStatsPresent = false),
            )

        val report = (refresher.refresh() as DomainResult.Success).value

        assertThat(report.duplicateRows).isEqualTo(1)
        assertThat(report.unlinkedRows).isEqualTo(3)
        assertThat(report.excludedTeamMatches)
            .isEqualTo(mapOf("PROVISIONAL" to 1, "NO_RATINGS" to 1, "BROKEN_TEAM_STATS" to 2))
        assertThat(report.changes).isEqualTo(FormChanges(2, 0, 3, 0))
        val saved = store.saved!!.associateBy { it.playerId }
        assertThat(saved.getValue(11).matches.map { it.fixtureId }).containsExactly(3L, 1L)
        assertThat(saved.getValue(12).minutes).isEqualTo(90)
    }

    @Test
    @DisplayName("요약은 선수 수와 (선수, 대회) 폼 수를 따로 세고, 비교 기준을 대회별로 남긴다")
    fun reportsPerLeague() {
        source.rows = listOf(app(1, 240, 11), app(2, 72, 11).copy(leagueId = 2), app(2, 72, 12).copy(leagueId = 2))

        val report = (refresher.refresh() as DomainResult.Success).value

        assertThat(report.players).isEqualTo(2)
        assertThat(report.forms).isEqualTo(3)
        assertThat(report.priors.map { it.leagueId }).containsExactly(1L, 2L)
        // 모두 한 경기뿐이라 검정할 수 없다
        assertThat(report.priors).allSatisfy {
            assertThat(it.scored).isFalse()
            assertThat(it.pValue).isNull()
        }
    }

    @Test
    @DisplayName("설정한 기간(기본 90일)의 경기만 읽고, 읽기는 잠금 안에서 한다")
    fun loadsLookbackWindowInsideLock() {
        source.rows = listOf(app(1, 240, 11))

        refresher.refresh()

        assertThat(source.range).isEqualTo(now.minus(90, ChronoUnit.DAYS) to now)
        assertThat(source.loadedInsideLock).isTrue()
    }

    @Test
    @DisplayName("결과가 비면 저장된 결과를 지우지 않고 실패로 돌려준다")
    fun emptyResultKeepsSavedForms() {
        source.rows = emptyList()

        val error = (refresher.refresh() as DomainResult.Fail).error as DomainFail.Validation

        assertThat(error.errors.single().code).isEqualTo("PLAYER_FORM_EMPTY_RESULT")
        assertThat(store.saved).isNull()
    }

    @Test
    @DisplayName("이미 계산 중이면 원본도 읽지 않고 실패로 돌려준다")
    fun failsWhenLocked() {
        source.rows = listOf(app(1, 240, 11))
        store.locked = true

        val error = (refresher.refresh() as DomainResult.Fail).error as DomainFail.Validation

        assertThat(error.errors.single().code).isEqualTo("PLAYER_FORM_REFRESH_IN_PROGRESS")
        assertThat(source.range).isNull()
    }

    @Test
    @DisplayName("미리보기는 바꾼 기준으로 계산만 하고 저장하지 않는다")
    fun previewDoesNotSave() {
        source.rows = listOf(app(1, 240, 11, minutes = 15), app(2, 72, 11, minutes = 15))

        val preview = refresher.preview(FormSettingsOverride(minMinutes = 10, lookbackDays = 30))

        assertThat(preview.report.changes).isNull()
        assertThat(preview.forms.single().qualifyingGames).isEqualTo(2)
        assertThat(source.range!!.first).isEqualTo(now.minus(30, ChronoUnit.DAYS))
        assertThat(store.saved).isNull()
    }

    private inner class FakeSource : FormSourcePort {
        var rows: List<FormAppearance> = emptyList()
        var range: Pair<Instant, Instant>? = null
        var loadedInsideLock = false

        override fun load(
            kickoffFrom: Instant,
            kickoffBefore: Instant,
        ): FormSource {
            range = kickoffFrom to kickoffBefore
            loadedInsideLock = store.working
            return FormSource(rows, unlinkedRows = 3)
        }
    }

    private class FakeStore : PlayerFormStore {
        var locked = false
        var working = false
        var saved: List<PlayerForm>? = null

        override fun <T : Any> exclusively(work: () -> T): T? {
            if (locked) return null
            working = true
            return work().also { working = false }
        }

        override fun sync(forms: List<PlayerForm>): FormChanges {
            saved = forms
            return FormChanges(forms.size, 0, forms.sumOf { it.games }, 0)
        }

        override fun findByTeams(teamIds: Collection<Long>): List<StoredForm> = emptyList()

        override fun findByPlayer(playerId: Long): List<StoredForm> = emptyList()
    }
}
