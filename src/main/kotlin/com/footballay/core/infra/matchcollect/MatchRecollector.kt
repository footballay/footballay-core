package com.footballay.core.infra.matchcollect

import com.footballay.core.domain.league.MatchCollect
import com.footballay.core.infra.dispatcher.match.MatchDataSyncDispatcher
import com.footballay.core.infra.dispatcher.match.MatchDataSyncResult
import com.footballay.core.infra.persistence.core.repository.FixtureCoreRepository
import com.footballay.core.infra.scheduler.AvailableFixtureCacheRefreshPublisher
import com.footballay.core.infra.scheduler.AvailableFixtureJobPhase
import com.footballay.core.infra.scheduler.config.MatchCollectProperties
import com.footballay.core.logger
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

data class MatchRecollectResult(
    val kickoffFrom: Instant,
    val kickoffTo: Instant,
    val targets: Int,
    val synced: Int,
    val failedFixtureUids: List<String>,
) {
    val failed: Int get() = failedFixtureUids.size
}

/**
 * 경기 직후 받은 데이터는 가채점이라, 하루 이상 지난 경기를 기존 match data sync로 다시 받습니다.
 *
 * 대상은 킥오프 + minAge ~ 킥오프 + maxAge 사이 경기 중
 * 경기 수집을 켠 리그의 경기 또는 available 경기입니다.
 * 수집 상태([com.footballay.core.infra.persistence.core.entity.FixtureMatchCollectState])는 건드리지 않습니다.
 */
@Component
class MatchRecollector(
    private val fixtureCoreRepository: FixtureCoreRepository,
    private val dispatcher: MatchDataSyncDispatcher,
    private val cacheRefreshPublisher: AvailableFixtureCacheRefreshPublisher,
    private val properties: MatchCollectProperties,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    fun recollect(): MatchRecollectResult {
        val now = Instant.now(clock)
        val kickoffFrom = now.minus(properties.recollect.maxAge)
        val kickoffTo = now.minus(properties.recollect.minAge)
        val targets = fixtureCoreRepository.findMatchRecollectTargets(kickoffFrom, kickoffTo, MatchCollect.NONE)

        val failed = mutableListOf<String>()
        targets.forEach { target ->
            val result =
                runCatching { dispatcher.syncByFixtureUid(target.uid) }
                    .getOrElse { e ->
                        MatchDataSyncResult.Error(e.message ?: e.javaClass.simpleName, kickoffTime = null)
                    }
            if (result is MatchDataSyncResult.Error) {
                log.warn("Match recollect failed - fixtureUid={}, message={}", target.uid, result.message)
                failed += target.uid
                return@forEach
            }
            if (target.available) {
                cacheRefreshPublisher.publishIfNeeded(target.uid, result, AvailableFixtureJobPhase.POST_MATCH)
            }
        }

        return MatchRecollectResult(
            kickoffFrom = kickoffFrom,
            kickoffTo = kickoffTo,
            targets = targets.size,
            synced = targets.size - failed.size,
            failedFixtureUids = failed,
        )
    }
}
