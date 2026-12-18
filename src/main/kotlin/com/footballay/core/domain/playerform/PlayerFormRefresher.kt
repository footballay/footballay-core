package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.calc.PlayerFormCalculator
import com.footballay.core.domain.playerform.metric.FormMetric
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.FormScope
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.PriorSummary
import com.footballay.core.domain.playerform.model.TeamMatch
import com.footballay.core.domain.playerform.port.FormSourcePort
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.rule.AppearanceExclusionRule
import com.footballay.core.domain.playerform.rule.TargetTeamSelector
import com.footballay.core.logger
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

/** 미리보기 결과. 저장하지 않은 계산 결과 전체를 돌려줍니다. */
data class FormPreview(
    val report: FormRefreshReport,
    val forms: List<PlayerForm>,
)

/** 미리보기에서 바꿔 볼 수 있는 기준값. null 이면 설정값을 그대로 씁니다. */
data class FormSettingsOverride(
    val window: Int? = null,
    val minMinutes: Int? = null,
    val minGames: Int? = null,
    val staleTeamDays: Long? = null,
)

/**
 * 폼 계산 진입점입니다. 스케줄 작업과 어드민 "다시 계산" 버튼이 같은 [refresh] 를 부릅니다.
 *
 * 흐름: 현재 시즌 찾기 → 재료 읽기 → 중복 행 거르기 → 대상 팀 고르기 → 제외 규칙 → 계산 → 통째 교체
 */
@Service
class PlayerFormRefresher(
    private val source: FormSourcePort,
    private val store: PlayerFormStore,
    private val rules: List<AppearanceExclusionRule>,
    private val teamSelector: TargetTeamSelector,
    private val metrics: List<FormMetric>,
    private val settings: PlayerFormSettings,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    fun refresh(leagueUid: String): DomainResult<FormRefreshReport, DomainFail> {
        val scope = FormScope(leagueUid)
        val computed = compute(scope, settings) ?: return notFound(leagueUid)
        val saved = store.replace(scope.key, computed.forms, computed.report.computedAt)
        if (!saved) {
            return DomainResult.Fail(
                DomainFail.Validation.single("PLAYER_FORM_REFRESH_IN_PROGRESS", "이미 같은 리그를 계산 중입니다", "leagueUid"),
            )
        }
        val report = computed.report.copy(saved = true)
        log.info("Player form refreshed - report={}", report)
        return DomainResult.Success(report)
    }

    fun preview(
        leagueUid: String,
        override: FormSettingsOverride = FormSettingsOverride(),
    ): DomainResult<FormPreview, DomainFail> {
        val applied =
            settings.copy(
                window = override.window ?: settings.window,
                minMinutes = override.minMinutes ?: settings.minMinutes,
                minGames = override.minGames ?: settings.minGames,
                staleTeamDays = override.staleTeamDays ?: settings.staleTeamDays,
            )
        val computed = compute(FormScope(leagueUid), applied) ?: return notFound(leagueUid)
        return DomainResult.Success(computed)
    }

    /** 스케줄 작업용. 리그 하나가 실패해도 나머지는 계속합니다. */
    fun refreshAll(): Map<String, DomainResult<FormRefreshReport, DomainFail>> =
        source.findRefreshTargetLeagueUids().associateWith { leagueUid ->
            try {
                refresh(leagueUid)
            } catch (e: Exception) {
                log.error("Player form refresh failed - leagueUid={}", leagueUid, e)
                DomainResult.Fail(DomainFail.Unknown(e.message ?: e.javaClass.simpleName))
            }
        }

    private fun compute(
        scope: FormScope,
        applied: PlayerFormSettings,
    ): FormPreview? {
        val startedAt = clock.millis()
        val now = Instant.now(clock)
        val seasonId = source.findCurrentSeasonId(scope.leagueUid) ?: return null
        val loaded = source.load(seasonId, now)

        val deduplicated = deduplicate(loaded.appearances)
        val teamMatches =
            deduplicated.groupBy { it.fixtureId to it.teamId }.map { (key, rows) ->
                TeamMatch(key.first, key.second, rows.first().kickoff, rows)
            }
        val targetTeams = teamSelector.select(teamMatches, now, applied)
        val excluded = mutableMapOf<String, Int>()
        val kept =
            teamMatches
                .filter { it.teamId in targetTeams }
                .filter { match ->
                    val rule = rules.firstOrNull { it.excludes(match, now, applied) } ?: return@filter true
                    excluded.merge(rule.reason, 1, Int::plus)
                    false
                }

        val activeMetrics = metrics.filter { it.key !in applied.disabledMetrics }.sortedBy { it.key }
        val result = PlayerFormCalculator(applied, activeMetrics).calculate(kept.flatMap { it.appearances })
        val report =
            FormRefreshReport(
                scopeKey = scope.key,
                leagueSeasonId = seasonId,
                computedAt = now,
                loadedRows = loaded.appearances.size,
                unlinkedRows = loaded.unlinkedRows,
                duplicateRows = loaded.appearances.size - deduplicated.size,
                teamMatches = teamMatches.size,
                excludedTeamMatches = excluded,
                staleTeams = teamMatches.map { it.teamId }.toSet().size - targetTeams.size,
                players = result.forms.size,
                eligiblePlayers = result.forms.count { it.eligible },
                prior =
                    result.prior.let {
                        PriorSummary(
                            mean = it.mean,
                            k = it.k,
                            tau = it.tau,
                            source = it.source.name,
                            players = it.players,
                        )
                    },
                elapsedMs = clock.millis() - startedAt,
                saved = false,
            )
        return FormPreview(report, result.forms)
    }

    /** 같은 경기에 같은 선수 행이 둘 이상이면 한 경기가 두 번 세지므로 하나만 남깁니다. 많이 뛴 행을 남깁니다. */
    private fun deduplicate(appearances: List<FormAppearance>): List<FormAppearance> {
        val groups = appearances.groupBy { it.fixtureId to it.playerId }
        val duplicates = groups.filterValues { it.size > 1 }
        if (duplicates.isNotEmpty()) {
            log.warn(
                "Duplicate player stat rows in form source - count={}, sample={}",
                duplicates.size,
                duplicates.keys.take(5),
            )
        }
        return groups.values.map { rows ->
            rows.maxWith(
                compareBy<FormAppearance> { it.minutes }.thenBy {
                    it.rating !=
                        null
                },
            )
        }
    }

    private fun notFound(leagueUid: String) = DomainResult.Fail(DomainFail.NotFound("LeagueCurrentSeason", leagueUid))
}
