package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.HighlightedForm
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.MetricStat

/**
 * 어드민 선수 폼 화면의 진입점. 웹 계층은 이 facade 만 부릅니다.
 */
interface AdminPlayerFormFacade {
    fun findFixtureForms(
        fixtureUid: String,
        limitPerTeam: Int,
        includeIneligible: Boolean,
    ): DomainResult<FixtureForms, DomainFail>

    fun findPlayerForms(playerUid: String): List<HighlightedForm>

    fun refresh(leagueUid: String): DomainResult<FormRefreshReport, DomainFail>

    /** 저장하지 않고 계산만 합니다. 결과에 선수·팀 uid 와 이름을 붙여 돌려줍니다. */
    fun preview(
        leagueUid: String,
        override: FormSettingsOverride,
    ): DomainResult<PlayerFormPreview, DomainFail>
}

data class PlayerFormPreview(
    val report: FormRefreshReport,
    val players: List<PreviewPlayer>,
)

/** 미리보기 한 줄. core 에서 사라진 선수·팀이면 uid·이름이 null 입니다. */
data class PreviewPlayer(
    val playerUid: String?,
    val playerName: String?,
    val teamUid: String?,
    val teamName: String?,
    val position: String,
    val formScore: Double,
    val avgRating: Double?,
    val games: Int,
    val minutes: Int,
    val eligible: Boolean,
    val stats: Map<String, MetricStat>,
)
