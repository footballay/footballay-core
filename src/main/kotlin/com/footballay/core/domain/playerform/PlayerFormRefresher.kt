package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.calc.PlayerFormCalculator
import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.PlayerForm
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.PriorSummary
import com.footballay.core.domain.playerform.model.TeamMatch
import com.footballay.core.domain.playerform.port.FormSourcePort
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.rule.AppearanceExclusionRule
import com.footballay.core.logger
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** 계산 결과 전체와 요약 */
data class FormPreview(
    val report: FormRefreshReport,
    val forms: List<PlayerForm>,
)

/** 미리보기에서 바꿔 볼 수 있는 기준값. null 이면 설정값을 그대로 씁니다. */
data class FormSettingsOverride(
    val window: Int? = null,
    val lookbackDays: Long? = null,
    val minMinutes: Int? = null,
    val minGames: Int? = null,
)

/**
 * 폼 계산 진입점입니다. 스케줄 작업과 어드민 "다시 계산" 버튼이 같은 [refresh] 를 부릅니다.
 *
 * 흐름: 최근 경기 읽기 → 중복 행 거르기 → 제외 규칙 → 계산 → 바뀐 행만 저장
 *
 * 점수가 상대값이라 경기 하나만 늘어도 여러 선수의 점수가 바뀝니다. 그래서 늘 전체를 다시 계산합니다.
 */
@Service
class PlayerFormRefresher(
    private val source: FormSourcePort,
    private val store: PlayerFormStore,
    private val rules: List<AppearanceExclusionRule>,
    private val settings: PlayerFormSettings,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    /** 결과가 비면 저장하지 않고 실패로 돌려줍니다. 원본이 비정상일 때 기존 결과가 전부 지워지는 것을 막습니다. */
    fun refresh(): DomainResult<FormRefreshReport, DomainFail> {
        val result =
            store.exclusively {
                val computed = compute(settings)
                if (computed.forms.isEmpty()) {
                    log.warn("Player form refresh skipped because result is empty - report={}", computed.report)
                    fail("PLAYER_FORM_EMPTY_RESULT", "계산 결과가 없어 기존 결과를 그대로 둡니다")
                } else {
                    DomainResult.Success(computed.report.copy(changes = store.sync(computed.forms)))
                }
            } ?: fail("PLAYER_FORM_REFRESH_IN_PROGRESS", "이미 계산 중입니다")
        if (result is DomainResult.Success) log.info("Player form refreshed - report={}", result.value)
        return result
    }

    fun preview(override: FormSettingsOverride = FormSettingsOverride()): FormPreview =
        compute(
            settings.copy(
                window = override.window ?: settings.window,
                lookbackDays = override.lookbackDays ?: settings.lookbackDays,
                minMinutes = override.minMinutes ?: settings.minMinutes,
                minGames = override.minGames ?: settings.minGames,
            ),
        )

    private fun compute(applied: PlayerFormSettings): FormPreview {
        val startedAt = clock.millis()
        val now = Instant.now(clock)
        val kickoffFrom = now.minus(Duration.ofDays(applied.lookbackDays))
        val loaded = source.load(kickoffFrom, now)

        val deduplicated = deduplicate(loaded.appearances)
        val teamMatches =
            deduplicated.groupBy { it.fixtureId to it.teamId }.map { (key, rows) ->
                TeamMatch(key.first, key.second, rows.first().kickoff, rows)
            }
        val excluded = sortedMapOf<String, Int>()
        val kept =
            teamMatches.filter { match ->
                val rule = rules.firstOrNull { it.excludes(match, now, applied) } ?: return@filter true
                excluded.merge(rule.reason, 1, Int::plus)
                false
            }

        val result = PlayerFormCalculator(applied).calculate(kept.flatMap { it.appearances })
        val report =
            FormRefreshReport(
                computedAt = now,
                kickoffFrom = kickoffFrom,
                loadedRows = loaded.appearances.size,
                unlinkedRows = loaded.unlinkedRows,
                duplicateRows = loaded.appearances.size - deduplicated.size,
                teamMatches = teamMatches.size,
                excludedTeamMatches = excluded,
                players = result.forms.distinctBy { it.teamId to it.playerId }.size,
                forms = result.forms.size,
                eligibleForms = result.forms.count { it.eligible },
                priors =
                    result.priors.map { (leagueId, it) ->
                        PriorSummary(
                            leagueId = leagueId,
                            scored = it.spread != null,
                            pValue = it.pValue,
                            mean = it.mean,
                            k = it.spread?.k,
                            tau = it.spread?.tau,
                            players = it.players,
                        )
                    },
                elapsedMs = clock.millis() - startedAt,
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
                compareBy<FormAppearance> { it.minutes }.thenBy(nullsFirst()) { it.rating }.thenBy { it.teamId },
            )
        }
    }

    private fun fail(
        code: String,
        message: String,
    ) = DomainResult.Fail(DomainFail.Validation.single(code, message, "playerForm"))
}
