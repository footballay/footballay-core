package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.PlayerRecentForm

/**
 * 선수 폼 조회의 진입점. 사용자용과 어드민용 웹 계층이 같이 씁니다. 다시 계산 같은 운영 작업은 [AdminPlayerFormFacade] 에 있습니다.
 */
interface PlayerFormFacade {
    /** 경기 양 팀 현재 선수단 전원의 폼, 합산 통계, 최근 경기 */
    fun findFixtureForms(fixtureUid: String): DomainResult<FixtureForms, DomainFail>

    /** 한 팀에서 뛴 한 선수의 폼과 경기별 기록 */
    fun findPlayerForm(
        teamUid: String,
        playerUid: String,
    ): DomainResult<PlayerRecentForm, DomainFail>
}
