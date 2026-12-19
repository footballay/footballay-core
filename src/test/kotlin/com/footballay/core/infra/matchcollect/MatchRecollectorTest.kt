package com.footballay.core.infra.matchcollect

import com.footballay.core.domain.league.MatchCollect
import com.footballay.core.infra.dispatcher.match.MatchDataSyncDispatcher
import com.footballay.core.infra.dispatcher.match.MatchDataSyncResult
import com.footballay.core.infra.persistence.core.read.MatchRecollectTarget
import com.footballay.core.infra.persistence.core.repository.FixtureCoreRepository
import com.footballay.core.infra.scheduler.AvailableFixtureCacheRefreshPublisher
import com.footballay.core.infra.scheduler.AvailableFixtureJobPhase
import com.footballay.core.infra.scheduler.config.MatchCollectProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class MatchRecollectorTest {
    private val now = Instant.parse("2026-12-19T10:00:00Z")
    private val repository: FixtureCoreRepository = mock()
    private val dispatcher: MatchDataSyncDispatcher = mock()
    private val publisher: AvailableFixtureCacheRefreshPublisher = mock()
    private val properties = MatchCollectProperties()
    private val recollector =
        MatchRecollector(repository, dispatcher, publisher, properties, Clock.fixed(now, ZoneOffset.UTC))

    private val post = MatchDataSyncResult.PostMatch(now, true, 2000)

    @Test
    fun `킥오프 기준 24시간 전부터 7일 전까지의 경기를 조회한다`() {
        whenever(repository.findMatchRecollectTargets(any(), any(), any())).thenReturn(emptyList())

        val result = recollector.recollect()

        verify(repository).findMatchRecollectTargets(
            now.minus(Duration.ofDays(7)),
            now.minus(Duration.ofHours(24)),
            MatchCollect.NONE,
        )
        assertThat(result.targets).isZero()
    }

    @Test
    fun `모든 대상을 match data sync로 다시 받고 available 경기만 캐시를 새로 고친다`() {
        whenever(repository.findMatchRecollectTargets(any(), any(), any()))
            .thenReturn(listOf(MatchRecollectTarget("collect", false), MatchRecollectTarget("avail", true)))
        whenever(dispatcher.syncByFixtureUid(any())).thenReturn(post)

        val result = recollector.recollect()

        verify(dispatcher).syncByFixtureUid("collect")
        verify(dispatcher).syncByFixtureUid("avail")
        verify(publisher).publishIfNeeded(eq("avail"), eq(post), eq(AvailableFixtureJobPhase.POST_MATCH))
        verify(publisher, never()).publishIfNeeded(eq("collect"), any(), any())
        assertThat(result.synced).isEqualTo(2)
        assertThat(result.failed).isZero()
    }

    @Test
    fun `실패한 경기는 기록하고 나머지는 계속 진행한다`() {
        whenever(repository.findMatchRecollectTargets(any(), any(), any()))
            .thenReturn(
                listOf(
                    MatchRecollectTarget("error", true),
                    MatchRecollectTarget("throws", false),
                    MatchRecollectTarget("ok", false),
                ),
            )
        whenever(dispatcher.syncByFixtureUid("error")).thenReturn(MatchDataSyncResult.Error("boom", null))
        whenever(dispatcher.syncByFixtureUid("throws")).thenThrow(IllegalStateException("down"))
        whenever(dispatcher.syncByFixtureUid("ok")).thenReturn(post)

        val result = recollector.recollect()

        verify(dispatcher).syncByFixtureUid("ok")
        verify(publisher, never()).publishIfNeeded(eq("error"), any(), any())
        assertThat(result.failedFixtureUids).containsExactly("error", "throws")
        assertThat(result.synced).isEqualTo(1)
    }

    @Test
    fun `기간은 설정값을 따른다`() {
        properties.recollect.minAge = Duration.ofHours(30)
        properties.recollect.maxAge = Duration.ofDays(14)
        whenever(repository.findMatchRecollectTargets(any(), any(), any())).thenReturn(emptyList())

        recollector.recollect()

        verify(repository).findMatchRecollectTargets(
            now.minus(Duration.ofDays(14)),
            now.minus(Duration.ofHours(30)),
            MatchCollect.NONE,
        )
    }
}
