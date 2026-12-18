package com.footballay.core.infra.precheck.scheduler

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.quartz.impl.StdSchedulerFactory
import java.time.Instant
import java.util.Properties

/** 메모리 Quartz에 실제로 trigger를 걸어 시작·끝 시각을 확인합니다. */
class PrecheckJobRegistrarTest {
    private val scheduler: Scheduler =
        StdSchedulerFactory(
            Properties().apply {
                setProperty("org.quartz.scheduler.instanceName", "precheck-test-${System.nanoTime()}")
                setProperty("org.quartz.threadPool.threadCount", "1")
                setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore")
            },
        ).scheduler
    private val registrar = PrecheckJobRegistrar(scheduler)
    private val kickoff = Instant.parse("2026-12-14T20:00:00Z")

    @AfterEach
    fun tearDown() = scheduler.shutdown()

    @Test
    @DisplayName("킥오프 전 등록은 KO-90m부터 PRE, KO부터 LIVE trigger를 건다")
    fun schedulesPreAndLive() {
        registrar.scheduleInitial(1L, kickoff, Instant.parse("2026-12-14T13:00:00Z"))

        val pre = scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(1L, "pre"))
        val live = scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(1L, "live"))
        assertThat(pre.startTime.toInstant()).isEqualTo(Instant.parse("2026-12-14T18:30:00Z"))
        assertThat(pre.endTime.toInstant()).isEqualTo(kickoff)
        assertThat(pre.jobDataMap.getString(PrecheckJobRegistrar.KEY_PHASE)).isEqualTo("PRE")
        assertThat(live.startTime.toInstant()).isEqualTo(kickoff)
        assertThat(live.endTime.toInstant()).isEqualTo(Instant.parse("2026-12-15T00:00:00Z"))
    }

    @Test
    @DisplayName("끝난 경기를 늦게 등록하면 PRE 없이 지금부터 LIVE를 최소 10분 건다")
    fun lateRegistration() {
        val now = Instant.parse("2026-12-16T00:00:00Z")
        registrar.scheduleInitial(2L, kickoff, now)

        assertThat(scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(2L, "pre"))).isNull()
        val live = scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(2L, "live"))
        assertThat(live.startTime.toInstant()).isEqualTo(now)
        assertThat(live.endTime.toInstant()).isEqualTo(now.plusSeconds(600))
    }

    @Test
    @DisplayName("킥오프가 늦춰지면 PRE·LIVE trigger를 새 킥오프 기준으로 다시 건다")
    fun reschedulesToLaterKickoff() {
        registrar.scheduleInitial(4L, kickoff, Instant.parse("2026-12-14T13:00:00Z"))
        val newKickoff = Instant.parse("2026-12-15T20:00:00Z")

        registrar.reschedule(4L, newKickoff, Instant.parse("2026-12-14T18:40:00Z"))

        val pre = scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(4L, "pre"))
        val live = scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(4L, "live"))
        assertThat(pre.startTime.toInstant()).isEqualTo(Instant.parse("2026-12-15T18:30:00Z"))
        assertThat(pre.endTime.toInstant()).isEqualTo(newKickoff)
        assertThat(live.startTime.toInstant()).isEqualTo(newKickoff)
        assertThat(live.endTime.toInstant()).isEqualTo(Instant.parse("2026-12-16T00:00:00Z"))
    }

    @Test
    @DisplayName("앞당겨진 킥오프가 이미 지났으면 PRE trigger를 지우고 지금부터 LIVE를 건다")
    fun reschedulesToPassedKickoff() {
        registrar.scheduleInitial(5L, kickoff, Instant.parse("2026-12-14T13:00:00Z"))
        val now = Instant.parse("2026-12-14T18:40:00Z")

        registrar.reschedule(5L, Instant.parse("2026-12-14T18:30:00Z"), now)

        assertThat(scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(5L, "pre"))).isNull()
        assertThat(scheduler.getTrigger(PrecheckJobRegistrar.triggerKey(5L, "live")).startTime.toInstant())
            .isEqualTo(now)
    }

    @Test
    @DisplayName("POST 전환은 PRE·LIVE trigger를 지우고 체크포인트 9개를 걸며 마지막에만 last 표시를 한다")
    fun switchesToPost() {
        registrar.scheduleInitial(3L, kickoff, Instant.parse("2026-12-14T13:00:00Z"))
        val end = Instant.parse("2026-12-14T21:55:00Z")

        registrar.switchToPost(3L, end)

        val triggers = scheduler.getTriggersOfJob(PrecheckJobRegistrar.jobKey(3L)).associateBy { it.key.name }
        assertThat(triggers.keys).hasSize(9).noneMatch { it.endsWith("-pre") || it.endsWith("-live") }
        assertThat(triggers.getValue("target-3-post-0").startTime.toInstant()).isEqualTo(end.plusSeconds(300))
        assertThat(triggers.getValue("target-3-post-8").startTime.toInstant()).isEqualTo(end.plusSeconds(86_400))
        assertThat(triggers.getValue("target-3-post-8").jobDataMap.getBoolean(PrecheckJobRegistrar.KEY_LAST)).isTrue()
        assertThat(triggers.getValue("target-3-post-0").jobDataMap.getBoolean(PrecheckJobRegistrar.KEY_LAST)).isFalse()
    }
}
