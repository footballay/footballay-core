package com.footballay.core.infra.precheck.evaluate

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.observation.CanonicalMetric
import com.footballay.core.infra.precheck.observation.EventKind
import com.footballay.core.infra.precheck.observation.EventObs
import com.footballay.core.infra.precheck.observation.FixtureObservation
import com.footballay.core.infra.precheck.observation.LineupPlayerObs
import com.footballay.core.infra.precheck.observation.NormalizedStatus
import com.footballay.core.infra.precheck.observation.Side
import java.time.Duration
import java.time.Instant

/**
 * 저장된 poll 타임라인 → 판정 리포트. 순수 함수입니다(Spring·JPA·HTTP 없음).
 * 같은 원문이면 언제 다시 돌려도 같은 결과가 나오므로, 규칙을 고친 뒤 지난 경기도 다시 계산할 수 있습니다.
 */
object PrecheckEvaluator {
    private val IN_PLAY = setOf(NormalizedStatus.LIVE_1H, NormalizedStatus.LIVE_2H, NormalizedStatus.LIVE_ET)
    private val STARTED =
        IN_PLAY +
            setOf(NormalizedStatus.HT, NormalizedStatus.BREAK_ET, NormalizedStatus.PEN, NormalizedStatus.FINISHED)
    private val STATUS_ORDER =
        mapOf(
            NormalizedStatus.NOT_STARTED to 0,
            NormalizedStatus.DELAYED to 0,
            NormalizedStatus.LIVE_1H to 1,
            NormalizedStatus.HT to 2,
            NormalizedStatus.LIVE_2H to 3,
            NormalizedStatus.BREAK_ET to 4,
            NormalizedStatus.LIVE_ET to 5,
            NormalizedStatus.PEN to 6,
            NormalizedStatus.FINISHED to 7,
        )
    private val GOAL_KINDS = setOf(EventKind.GOAL, EventKind.OWN_GOAL, EventKind.PENALTY_GOAL)
    private val CARD_KINDS = setOf(EventKind.YELLOW_CARD, EventKind.RED_CARD, EventKind.YELLOW_RED_CARD)

    /** 경기 중 줄어들면 안 되는 누적 지표입니다. */
    private val CUMULATIVE =
        CanonicalMetric.entries - setOf(CanonicalMetric.POSSESSION_PCT, CanonicalMetric.PASS_ACCURACY_PCT)

    /** 2026-12-14 관측에서 두 provider의 같은 감소는 0~60초 차이로 보였습니다. provider 간 반영 지연 여유를 두어 5분으로 잡습니다. */
    private val SHARED_REGRESSION_WINDOW: Duration = Duration.ofMinutes(5)

    fun evaluate(
        scheduledKickoffAt: Instant?,
        entries: List<TimelineEntry>,
    ): PrecheckReport {
        val sorted = entries.sortedBy { it.requestedAt }
        val byProvider = PrecheckProvider.entries.associateWith { p -> sorted.filter { it.provider == p } }
        val reference = reference(scheduledKickoffAt, byProvider.getValue(PrecheckProvider.SPORTMONKS))
        val regressions =
            byProvider.mapValues { (_, list) ->
                cumulativeRegressions(list.filter { it.observation != null })
            }
        val reports =
            byProvider.mapValues { (provider, list) ->
                val others = regressions.filterKeys { it != provider }.values.flatten()
                providerReport(reference, list, separateSharedRegressions(regressions.getValue(provider), others))
            }
        return PrecheckReport(reference, reports, comparison(byProvider, reports))
    }

    private fun reference(
        scheduled: Instant?,
        sm: List<TimelineEntry>,
    ): ReferenceTimes {
        val observations = sm.mapNotNull { it.observation }
        val actual = observations.lastOrNull { it.actualKickoffAt != null }?.actualKickoffAt
        val secondHalf = observations.lastOrNull { it.secondHalfStartAt != null }?.secondHalfStartAt
        return ReferenceTimes(
            scheduledKickoffAt = scheduled,
            actualKickoffAt = actual ?: scheduled,
            secondHalfStartAt = secondHalf,
            actualKickoffSource = if (actual != null) "SPORTMONKS_PERIODS" else "SCHEDULED",
        )
    }

    private fun providerReport(
        ref: ReferenceTimes,
        entries: List<TimelineEntry>,
        regressions: CumulativeStatRegressions,
    ): ProviderReport {
        val observed = entries.filter { it.observation != null }
        return ProviderReport(
            lineup = lineup(ref, observed),
            live = live(ref, observed),
            post = post(observed),
            issues = issues(observed, regressions),
            api = api(entries),
        )
    }

    // ---------- G1 ----------

    private fun lineup(
        ref: ReferenceTimes,
        observed: List<TimelineEntry>,
    ): LineupReport {
        val kickoff = ref.actualKickoffAt
        val withLineup = observed.filter { hasFullLineup(it.observation!!) }
        val first = withLineup.firstOrNull()
        val confirmed =
            observed.firstOrNull {
                it.observation!!.lineupConfirmed == true && hasFullLineup(it.observation)
            }
        val atKickoff =
            kickoff?.let { k -> withLineup.lastOrNull { !it.requestedAt.isAfter(k) } ?: withLineup.firstOrNull() }
        val idComplete = withLineup.firstOrNull { lineupIdNull(it.observation!!).count == 0 }

        var starterChanges = 0
        var formationChanges = 0
        withoutPredictedLineups(withLineup).zipWithNext().forEach { (a, b) ->
            if (starterKey(a.observation!!) != starterKey(b.observation!!)) starterChanges++
            if (formations(a.observation) != formations(b.observation)) formationChanges++
        }

        return LineupReport(
            firstSeenAt = first?.requestedAt,
            leadMinutes = minutesBetween(first?.requestedAt, kickoff),
            confirmedFirstSeenAt = confirmed?.requestedAt,
            confirmedLeadMinutes = minutesBetween(confirmed?.requestedAt, kickoff),
            completenessAtFirst = first?.observation?.let(::completeness),
            idNullAtFirst = first?.observation?.let(::lineupIdNull),
            idNullAtKickoff = atKickoff?.observation?.let(::lineupIdNull),
            idCompleteAt = idComplete?.requestedAt,
            starterChangesAfterOfficial = starterChanges,
            formationChangesAfterOfficial = formationChanges,
        )
    }

    /** Sportmonks 예상 라인업(confirmed=false)을 뺍니다. ApiSports는 확정 여부를 주지 않으므로(null) 그대로 둡니다. */
    private fun withoutPredictedLineups(withLineup: List<TimelineEntry>): List<TimelineEntry> =
        withLineup.filter { it.observation!!.lineupConfirmed != false }

    private fun hasFullLineup(o: FixtureObservation): Boolean {
        val lineups = o.lineups ?: return false
        return lineups.size == 2 && lineups.all { it.starters.size == 11 }
    }

    private fun lineupPlayers(o: FixtureObservation): List<LineupPlayerObs> =
        o.lineups.orEmpty().flatMap {
            it.starters +
                it.bench
        }

    private fun lineupIdNull(o: FixtureObservation): Ratio {
        val players = lineupPlayers(o)
        return Ratio(players.count { it.playerId == null || it.playerId == 0L }, players.size)
    }

    private fun starterKey(o: FixtureObservation): Set<String> =
        o.lineups
            .orEmpty()
            .flatMap { l -> l.starters.map { "${l.side}:${it.playerId ?: it.name}" } }
            .toSet()

    private fun formations(o: FixtureObservation): List<String?> =
        o.lineups.orEmpty().sortedBy {
            it.side
        }.map { it.formation }

    private fun completeness(o: FixtureObservation): LineupCompleteness {
        val lineups = o.lineups.orEmpty().sortedBy { it.side }
        val players = lineupPlayers(o)
        return LineupCompleteness(
            starters = lineups.map { it.starters.size },
            bench = lineups.map { it.bench.size },
            formations = lineups.map { it.formation },
            missingPosition = players.count { it.position.isNullOrBlank() },
            missingJersey = players.count { it.jerseyNumber == null },
        )
    }

    // ---------- G2 ----------

    private fun live(
        ref: ReferenceTimes,
        observed: List<TimelineEntry>,
    ): LiveReport {
        val firstInPlay = observed.firstOrNull { it.observation!!.status in STARTED }
        val ht = observed.firstOrNull { it.observation!!.status == NormalizedStatus.HT }
        val secondHalf = observed.firstOrNull { it.observation!!.status == NormalizedStatus.LIVE_2H }
        val finished = observed.firstOrNull { it.observation!!.status == NormalizedStatus.FINISHED }

        val statFirstSeen = linkedMapOf<String, Instant>()
        CanonicalMetric.entries.forEach { metric ->
            observed
                .firstOrNull { e -> e.observation!!.teamStats?.values?.any { it.containsKey(metric) } == true }
                ?.let { statFirstSeen[metric.name] = it.requestedAt }
        }
        val playerStatsFirst = observed.firstOrNull { !it.observation!!.playerStats.isNullOrEmpty() }

        return LiveReport(
            firstInPlaySeenAt = firstInPlay?.requestedAt,
            liveStartLagSeconds = secondsBetween(ref.actualKickoffAt, firstInPlay?.requestedAt),
            halfTimeFirstSeenAt = ht?.requestedAt,
            secondHalfFirstSeenAt = secondHalf?.requestedAt,
            finishedFirstSeenAt = finished?.requestedAt,
            statsStallMaxSeconds = stallMax(observed) { it.observation!!.teamStats?.toString() },
            minuteLagMaxMinutes = minuteLagMax(ref, observed),
            statFirstSeenAt = statFirstSeen,
            playerStatsFirstSeenAt = playerStatsFirst?.requestedAt,
            statCoverageAtHalfTime = ht?.observation?.let(::statCoverage),
            statCoverageAtFinish = finished?.observation?.let(::statCoverage),
        )
    }

    /**
     * 진행 중(전·후반·연장) poll 사이에서 [key]가 바뀌지 않은 최장 구간. HT는 원래 멈춰 있으므로 구간을 끊습니다.
     * 스코어·이벤트는 20분 넘게 안 바뀌는 게 정상이라 경기 중 계속 바뀌는 팀 통계에만 씁니다.
     */
    private fun stallMax(
        observed: List<TimelineEntry>,
        key: (TimelineEntry) -> String?,
    ): Long? {
        var max: Long? = null
        var since: Instant? = null
        var lastKey: String? = null
        observed.forEach { e ->
            if (e.observation!!.status !in IN_PLAY) {
                since = null
                lastKey = null
                return@forEach
            }
            val k = key(e)
            if (since == null || k != lastKey) {
                since = e.requestedAt
                lastKey = k
            } else {
                val length = Duration.between(since, e.requestedAt).seconds
                if (max == null || length > max!!) max = length
            }
        }
        return max
    }

    /** 실제 경과 시간으로 계산한 경기 분 − provider가 보고한 minute. 기준 시각이 없으면 계산하지 않습니다. */
    private fun minuteLagMax(
        ref: ReferenceTimes,
        observed: List<TimelineEntry>,
    ): Long? =
        observed
            .mapNotNull { e ->
                val o = e.observation!!
                val reported = o.minute ?: return@mapNotNull null
                val expected =
                    when (o.status) {
                        NormalizedStatus.LIVE_1H ->
                            ref.actualKickoffAt?.let { Duration.between(it, e.requestedAt).toMinutes() }
                        NormalizedStatus.LIVE_2H ->
                            ref.secondHalfStartAt?.let { 45 + Duration.between(it, e.requestedAt).toMinutes() }
                        else -> null
                    } ?: return@mapNotNull null
                expected - reported
            }.maxOrNull()

    private fun statCoverage(o: FixtureObservation): Ratio {
        val stats = o.teamStats.orEmpty()
        val present = CanonicalMetric.entries.count { m -> Side.entries.all { stats[it]?.containsKey(m) == true } }
        return Ratio(present, CanonicalMetric.entries.size)
    }

    // ---------- G3 ----------

    private fun post(observed: List<TimelineEntry>): PostReport {
        val finishedAt = observed.firstOrNull { it.observation!!.status == NormalizedStatus.FINISHED }?.requestedAt
        val lastChange =
            observed
                .zipWithNext()
                .lastOrNull { (a, b) -> a.contentHash != b.contentHash }
                ?.second
                ?.requestedAt
        val passPct =
            observed.firstOrNull { e ->
                e.observation!!.teamStats?.values?.any { it.containsKey(CanonicalMetric.PASS_ACCURACY_PCT) } == true
            }

        val tracked = trackedValues(observed)
        val converged = linkedMapOf<String, Long>()
        val postChanges = mutableListOf<String>()
        if (finishedAt != null) {
            tracked.forEach { (name, series) ->
                val lastChangeAt =
                    series.zipWithNext().lastOrNull { (a, b) -> a.second != b.second }?.second?.first
                        ?: return@forEach
                if (lastChangeAt.isAfter(finishedAt)) {
                    converged[name] = Duration.between(finishedAt, lastChangeAt).toMinutes()
                    val before = series.lastOrNull { !it.first.isAfter(finishedAt) }?.second
                    postChanges += "$name: $before → ${series.last().second}"
                }
            }
        }

        return PostReport(
            lastContentChangeAt = lastChange,
            lastContentChangeAfterFinishMinutes = minutesBetween(finishedAt, lastChange),
            passAccuracyFirstSeenAt = passPct?.requestedAt,
            passAccuracyFirstSeenPhase = passPct?.let { phaseLabel(it) },
            convergedAfterFinishMinutes = converged,
            postFinishChanges = postChanges,
        )
    }

    private fun phaseLabel(e: TimelineEntry): String =
        when {
            e.phase == PrecheckPhase.POST -> "POST"
            e.observation!!.status == NormalizedStatus.FINISHED -> "FINISHED"
            else -> e.observation.status.name
        }

    /** 수렴을 볼 항목: 스코어, 이벤트 수, 선수 통계 수, 팀 지표(편별). */
    private fun trackedValues(observed: List<TimelineEntry>): Map<String, List<Pair<Instant, String?>>> {
        val result = linkedMapOf<String, MutableList<Pair<Instant, String?>>>()

        fun add(
            name: String,
            at: Instant,
            value: String?,
        ) = result.getOrPut(name) { mutableListOf() }.add(at to value)
        observed.forEach { e ->
            val o = e.observation!!
            add("score", e.requestedAt, o.score?.let { "${it.home}-${it.away}" })
            add("events", e.requestedAt, o.events?.size?.toString())
            add("playerStats", e.requestedAt, o.playerStats?.size?.toString())
            add("playerRatings", e.requestedAt, o.playerStats?.mapNotNull { it.rating }?.sum()?.toString())
            CanonicalMetric.entries.forEach { m ->
                Side.entries.forEach { s ->
                    add("$m.$s", e.requestedAt, o.teamStats?.get(s)?.get(m)?.value?.toString())
                }
            }
        }
        return result
    }

    // ---------- 공통 이슈 ----------

    private fun issues(
        observed: List<TimelineEntry>,
        regressions: CumulativeStatRegressions,
    ): IssueReport {
        val final = observed.lastOrNull()?.observation
        return IssueReport(
            statusRegressions = statusRegressions(observed),
            eventMutations = eventMutations(observed),
            substitutionDirection = final?.let(::substitutionDirection),
            substitutionDirectionFlips = substitutionFlips(observed),
            scoreEventMismatch = final?.let(::scoreEventMismatch),
            idNullAtFinal = final?.let(::idNullBySection).orEmpty(),
            playersMissingFromLineup = final?.let(::playersMissingFromLineup).orEmpty(),
            valueRangeViolations = final?.let(::valueRange).orEmpty(),
            cumulativeStatRegressions = regressions,
        )
    }

    private fun statusRegressions(observed: List<TimelineEntry>): List<String> =
        observed.zipWithNext().mapNotNull { (a, b) ->
            val from = STATUS_ORDER[a.observation!!.status]
            val to = STATUS_ORDER[b.observation!!.status]
            if (from != null && to != null && to < from) {
                "${b.requestedAt}: ${a.observation.status}(${a.observation.rawStatus}) → ${b.observation.status}(${b.observation.rawStatus})"
            } else {
                null
            }
        }

    /**
     * 한 번 보인 이벤트의 삭제·변경. Sportmonks는 이벤트 id로, ApiSports는 id가 없어 (종류, 분, 편, 선수 이름) 지문으로 추적합니다.
     * ApiSports 지문은 선수 정정도 "삭제 + 추가"로 보이므로 삭제 목록을 그대로 신뢰하지 말고 원문으로 확인해야 합니다.
     */
    private fun eventMutations(observed: List<TimelineEntry>): List<String> {
        val result = mutableListOf<String>()
        var previous: Map<String, EventObs>? = null
        observed.forEach { e ->
            val events = e.observation!!.events ?: return@forEach
            val current = events.groupBy(::eventKey).mapValues { it.value.first() }
            previous?.let { prev ->
                prev.forEach { (key, before) ->
                    val after = current[key]
                    when {
                        after == null -> result += "${e.requestedAt}: removed ${describe(before)}"
                        before.providerEventId != null && after != before ->
                            result += "${e.requestedAt}: changed ${describe(before)} → ${describe(after)}"
                    }
                }
            }
            previous = current
        }
        return result
    }

    private fun eventKey(ev: EventObs): String =
        ev.providerEventId?.let { "id:$it" }
            ?: listOf(
                ev.kind,
                ev.minute,
                ev.extraMinute,
                ev.side,
                pairKey(ev),
            ).joinToString("|")

    /** player/related 순서와 무관한 두 선수 키. ApiSports는 교체 IN/OUT 순서가 poll마다 바뀔 수 있습니다. */
    private fun pairKey(ev: EventObs): String =
        listOf(ev.playerName.orEmpty(), ev.relatedPlayerName.orEmpty()).sorted().joinToString("+")

    private fun describe(ev: EventObs) =
        "${ev.kind}(${ev.rawType}) ${ev.minute}${ev.extraMinute?.let { "+$it" } ?: ""}' ${ev.side} " +
            "${ev.playerName}/${ev.relatedPlayerName}"

    /** 같은 교체(분, 편, 두 선수)인데 player/related 순서가 poll 사이에 뒤바뀐 경우. */
    private fun substitutionFlips(observed: List<TimelineEntry>): List<String> {
        val firstOrder = mutableMapOf<String, Pair<String?, String?>>()
        val flips = linkedSetOf<String>()
        observed.forEach { e ->
            e.observation!!.events.orEmpty().filter { it.kind == EventKind.SUBSTITUTION }.forEach { ev ->
                val key =
                    listOf(
                        ev.minute,
                        ev.extraMinute,
                        ev.side,
                        pairKey(ev),
                    ).joinToString("|")
                val order = ev.playerName to ev.relatedPlayerName
                val seen = firstOrder.putIfAbsent(key, order)
                if (seen != null &&
                    seen != order
                ) {
                    flips += "${e.requestedAt}: ${describe(ev)} (처음 ${seen.first}/${seen.second})"
                }
            }
        }
        return flips.toList()
    }

    private fun substitutionDirection(o: FixtureObservation): SubstitutionDirection? {
        val subs = o.events.orEmpty().filter { it.kind == EventKind.SUBSTITUTION }
        if (subs.isEmpty() || o.lineups.isNullOrEmpty()) return null
        val starters = o.lineups.flatMap { l -> l.starters.map { identity(it.playerId, it.name) } }.toSet()
        val bench = o.lineups.flatMap { l -> l.bench.map { identity(it.playerId, it.name) } }.toSet()
        var isIn = 0
        var isOut = 0
        var unknown = 0
        subs.forEach { ev ->
            val player = identity(ev.playerId, ev.playerName)
            val related = identity(ev.relatedPlayerId, ev.relatedPlayerName)
            when {
                player in bench && related in starters -> isIn++
                player in starters && related in bench -> isOut++
                // 교체 투입 선수가 다시 나가는 경우는 둘 다 벤치 명단이라 방향을 판단하지 않습니다.
                else -> unknown++
            }
        }
        return SubstitutionDirection(subs.size, isIn, isOut, unknown)
    }

    private fun identity(
        id: Long?,
        name: String?,
    ): String = if (id != null && id != 0L) "id:$id" else "name:${name?.trim()?.lowercase()}"

    private fun scoreEventMismatch(o: FixtureObservation): String? {
        val score = o.score ?: return null
        val events = o.events ?: return null
        val goals = events.count { it.kind in GOAL_KINDS }
        val total = (score.home ?: 0) + (score.away ?: 0)
        return if (goals != total) "score ${score.home}-${score.away} vs goal events $goals" else null
    }

    private fun idNullBySection(o: FixtureObservation): Map<String, Ratio> {
        val result = linkedMapOf<String, Ratio>()
        o.lineups?.let { result["lineups"] = lineupIdNull(o) }
        o.events?.filter { it.playerName != null }?.let { evs ->
            result["events"] = Ratio(evs.count { it.playerId == null || it.playerId == 0L }, evs.size)
        }
        o.playerStats?.let { ps ->
            result["playerStats"] =
                Ratio(ps.count { it.playerId == null || it.playerId == 0L }, ps.size)
        }
        return result
    }

    private fun playersMissingFromLineup(o: FixtureObservation): List<String> {
        val lineupIds = lineupPlayers(o).mapNotNull { it.playerId }.filter { it != 0L }.toSet()
        if (lineupIds.isEmpty()) return emptyList()
        val fromEvents =
            o.events.orEmpty().flatMap { ev ->
                listOfNotNull(
                    ev.playerId?.takeIf {
                        it != 0L && it !in lineupIds
                    }?.let { "event ${ev.kind} ${ev.minute}': ${ev.playerName}($it)" },
                    ev.relatedPlayerId
                        ?.takeIf { it != 0L && it !in lineupIds }
                        ?.let { "event ${ev.kind} ${ev.minute}' related: ${ev.relatedPlayerName}($it)" },
                )
            }
        val fromStats =
            o.playerStats
                .orEmpty()
                .filter { it.playerId != null && it.playerId != 0L && it.playerId !in lineupIds }
                .map { "playerStats: ${it.name}(${it.playerId})" }
        return fromEvents + fromStats
    }

    private fun valueRange(o: FixtureObservation): List<String> {
        val stats = o.teamStats ?: return emptyList()
        val result = mutableListOf<String>()
        val possession = Side.entries.mapNotNull { stats[it]?.get(CanonicalMetric.POSSESSION_PCT)?.value }
        if (possession.size == 2 &&
            kotlin.math.abs(possession.sum() - 100) > 1
        ) {
            result += "possession sum ${possession.sum()}"
        }
        Side.entries.forEach { side ->
            val s = stats[side] ?: return@forEach
            val total = s[CanonicalMetric.PASSES_TOTAL]?.value
            val accurate = s[CanonicalMetric.PASSES_ACCURATE]?.value
            if (total != null &&
                accurate != null &&
                accurate > total
            ) {
                result += "$side accurate passes $accurate > total $total"
            }
            val pct = s[CanonicalMetric.PASS_ACCURACY_PCT]?.value
            if (pct != null && total != null && accurate != null && total > 0) {
                val computed = accurate / total * 100
                if (kotlin.math.abs(computed - pct) >
                    2
                ) {
                    result += "$side pass % $pct vs computed ${"%.1f".format(computed)}"
                }
            }
            val shots = s[CanonicalMetric.SHOTS_TOTAL]?.value
            val onTarget = s[CanonicalMetric.SHOTS_ON_TARGET]?.value
            if (shots != null &&
                onTarget != null &&
                onTarget > shots
            ) {
                result += "$side shots on target $onTarget > total $shots"
            }
        }
        o.events.orEmpty().filter { (it.minute ?: 0) < 0 }.forEach { result += "negative minute ${describe(it)}" }
        return result
    }

    private data class StatRegression(
        val at: Instant,
        val metric: CanonicalMetric,
        val side: Side,
        val from: Double,
        val to: Double,
    ) {
        override fun toString() = "$at: $metric.$side $from → $to"
    }

    private fun cumulativeRegressions(observed: List<TimelineEntry>): List<StatRegression> =
        observed.zipWithNext().flatMap { (a, b) ->
            val before = a.observation!!.teamStats ?: return@flatMap emptyList()
            val after = b.observation!!.teamStats ?: return@flatMap emptyList()
            CUMULATIVE.flatMap { m ->
                Side.entries.mapNotNull { s ->
                    val x = before[s]?.get(m)?.value
                    val y = after[s]?.get(m)?.value
                    if (x != null && y != null && y < x) StatRegression(b.requestedAt, m, s, x, y) else null
                }
            }
        }

    private fun separateSharedRegressions(
        own: List<StatRegression>,
        others: List<StatRegression>,
    ): CumulativeStatRegressions {
        val (shared, only) = own.partition { mine -> others.any { isSameDrop(mine, it) } }
        return CumulativeStatRegressions(shared.map { it.toString() }, only.map { it.toString() })
    }

    /** 절대값은 provider마다 다를 수 있어(예: 선수 합 파생) 줄어든 폭으로 비교합니다. */
    private fun isSameDrop(
        a: StatRegression,
        b: StatRegression,
    ): Boolean =
        a.metric == b.metric &&
            a.side == b.side &&
            a.from - a.to == b.from - b.to &&
            Duration.between(a.at, b.at).abs() <= SHARED_REGRESSION_WINDOW

    // ---------- C-API ----------

    private fun api(entries: List<TimelineEntry>): ApiReport {
        val called = entries.filter { it.durationMs != null }
        val durations = called.mapNotNull { it.durationMs }.sorted()
        val liveGap =
            called
                .filter { it.phase == PrecheckPhase.LIVE }
                .zipWithNext()
                .maxOfOrNull { (a, b) -> Duration.between(a.requestedAt, b.requestedAt).seconds }
        return ApiReport(
            calls = called.size,
            skipped = entries.size - called.size,
            errors = called.mapNotNull { it.errorCode }.groupingBy { it }.eachCount(),
            durationP50Ms = percentile(durations, 0.50),
            durationP95Ms = percentile(durations, 0.95),
            durationMaxMs = durations.lastOrNull(),
            minRateLimitRemaining = called.mapNotNull { it.rateLimitRemaining }.minOrNull(),
            maxLiveGapSeconds = liveGap,
        )
    }

    private fun percentile(
        sorted: List<Int>,
        p: Double,
    ): Int? = if (sorted.isEmpty()) null else sorted[((sorted.size - 1) * p).toInt()]

    // ---------- 비교 ----------

    private fun comparison(
        byProvider: Map<PrecheckProvider, List<TimelineEntry>>,
        reports: Map<PrecheckProvider, ProviderReport>,
    ): Comparison {
        val sm = reports.getValue(PrecheckProvider.SPORTMONKS)
        val apiSports = reports.getValue(PrecheckProvider.API_SPORTS)
        val milestones =
            listOf(
                // Sportmonks는 예상 라인업(confirmed=false)을 며칠 전부터 주므로 확정 시점끼리 비교합니다.
                milestone("lineupOfficialFirstSeen", sm.lineup.confirmedFirstSeenAt, apiSports.lineup.firstSeenAt),
                milestone("inPlayFirstSeen", sm.live.firstInPlaySeenAt, apiSports.live.firstInPlaySeenAt),
                milestone("halfTimeFirstSeen", sm.live.halfTimeFirstSeenAt, apiSports.live.halfTimeFirstSeenAt),
                milestone("secondHalfFirstSeen", sm.live.secondHalfFirstSeenAt, apiSports.live.secondHalfFirstSeenAt),
                milestone("finishedFirstSeen", sm.live.finishedFirstSeenAt, apiSports.live.finishedFirstSeenAt),
                milestone(
                    "playerStatsFirstSeen",
                    sm.live.playerStatsFirstSeenAt,
                    apiSports.live.playerStatsFirstSeenAt,
                ),
                milestone(
                    "passAccuracyFirstSeen",
                    sm.post.passAccuracyFirstSeenAt,
                    apiSports.post.passAccuracyFirstSeenAt,
                ),
            )

        val smObs = byProvider.getValue(PrecheckProvider.SPORTMONKS).filter { it.observation != null }
        val asObs = byProvider.getValue(PrecheckProvider.API_SPORTS).filter { it.observation != null }
        val scoreNames =
            (smObs + asObs)
                .sortedBy { it.requestedAt }
                .mapNotNull { e -> e.observation!!.score?.let { "${it.home}-${it.away}" } }
                .distinct()
        val scoreStates =
            scoreNames.map { score ->
                milestone(
                    "score $score",
                    smObs.firstOrNull { scoreOf(it) == score }?.requestedAt,
                    asObs.firstOrNull { scoreOf(it) == score }?.requestedAt,
                )
            }

        val eventCounts =
            listOf(
                "goals" to GOAL_KINDS,
                "cards" to CARD_KINDS,
                "subs" to setOf(EventKind.SUBSTITUTION),
            ).flatMap { (label, kinds) ->
                val max =
                    (smObs + asObs).maxOfOrNull { e -> e.observation!!.events.orEmpty().count { it.kind in kinds } }
                        ?: 0
                (1..max).map { n ->
                    milestone(
                        "$label >= $n",
                        smObs.firstOrNull { e ->
                            e.observation!!.events.orEmpty().count { it.kind in kinds } >= n
                        }?.requestedAt,
                        asObs.firstOrNull { e ->
                            e.observation!!.events.orEmpty().count { it.kind in kinds } >= n
                        }?.requestedAt,
                    )
                }
            }

        return Comparison(
            milestones = milestones,
            scoreStates = scoreStates,
            eventCountMilestones = eventCounts,
            finalScore =
                mapOf(
                    PrecheckProvider.SPORTMONKS to smObs.lastOrNull()?.let(::scoreOf),
                    PrecheckProvider.API_SPORTS to asObs.lastOrNull()?.let(::scoreOf),
                ),
        )
    }

    private fun scoreOf(e: TimelineEntry): String? = e.observation!!.score?.let { "${it.home}-${it.away}" }

    private fun milestone(
        name: String,
        sm: Instant?,
        apiSports: Instant?,
    ) = Milestone(
        name,
        sm,
        apiSports,
        if (sm != null &&
            apiSports != null
        ) {
            Duration.between(sm, apiSports).seconds
        } else {
            null
        },
    )

    private fun minutesBetween(
        from: Instant?,
        to: Instant?,
    ): Long? = if (from != null && to != null) Duration.between(from, to).toMinutes() else null

    private fun secondsBetween(
        from: Instant?,
        to: Instant?,
    ): Long? = if (from != null && to != null) Duration.between(from, to).seconds else null
}
