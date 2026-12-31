package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FormSettingsOverride
import com.footballay.core.domain.playerform.model.FormRefreshReport
import com.footballay.core.domain.playerform.model.RecentStatsSummary

/**
 * 선수 폼 운영 작업(다시 계산, 미리보기)의 진입점. 저장된 폼 조회는 [PlayerFormFacade] 에 있습니다.
 */
interface AdminPlayerFormFacade {
    fun refresh(): DomainResult<FormRefreshReport, DomainFail>

    /** 저장하지 않고 계산만 합니다. 결과에 선수·팀·대회 uid 와 이름을 붙여 돌려줍니다. */
    fun preview(override: FormSettingsOverride): PlayerFormPreview
}

data class PlayerFormPreview(
    val report: FormRefreshReport,
    val players: List<PreviewPlayer>,
)

/** 미리보기 한 줄. (팀, 선수, 대회)마다 하나이고, core 에서 사라진 선수·팀·대회면 uid·이름이 null 입니다. */
data class PreviewPlayer(
    val playerUid: String?,
    val playerName: String?,
    val teamUid: String?,
    val teamName: String?,
    val leagueUid: String?,
    val leagueName: String?,
    val position: String,
    val formScore: Double?,
    val avgRating: Double?,
    val adjustedRating: Double?,
    val games: Int,
    val qualifyingGames: Int,
    val minutes: Int,
    val eligible: Boolean,
    val recentStats: RecentStatsSummary,
)
