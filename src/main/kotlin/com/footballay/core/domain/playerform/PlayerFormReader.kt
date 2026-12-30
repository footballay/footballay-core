package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.PlayerFormDetail
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.SquadPlayer
import com.footballay.core.domain.playerform.port.TeamRef
import org.springframework.stereotype.Service

/**
 * @property players 현재 선수단 전원. 폼 점수 높은 순이고, 노출 기준 미달 선수와 폼이 없는 선수가 그 뒤에 옵니다.
 * @property featured [players] 중 주목할 선수. 노출 기준을 넘은 선수의 폼 점수 상위
 */
data class TeamForms(
    val team: TeamRef,
    val players: List<SquadPlayer>,
    val featured: List<SquadPlayer>,
)

data class FixtureForms(
    val fixture: FixtureContext,
    val home: TeamForms?,
    val away: TeamForms?,
)

data class PlayerRecentForm(
    val detail: PlayerFormDetail,
    val summary: RecentStatsSummary,
)

/** 폼 조회 진입점입니다. 점수를 다시 계산하지 않고 저장된 결과만 읽습니다. */
@Service
class PlayerFormReader(
    private val fixtureContextPort: FixtureContextPort,
    private val store: PlayerFormStore,
) {
    /** 경기 양 팀 현재 선수단의 폼과, 팀별 주목할 선수 [featuredPerTeam] 명 */
    fun findForFixture(
        fixtureUid: String,
        featuredPerTeam: Int,
    ): DomainResult<FixtureForms, DomainFail> {
        val fixture =
            fixtureContextPort.find(fixtureUid) ?: return DomainResult.Fail(DomainFail.NotFound("Fixture", fixtureUid))
        val byTeam = store.findSquads(listOfNotNull(fixture.home, fixture.away).map { it.id }).groupBy { it.teamId }

        fun teamForms(team: TeamRef?) =
            team?.let {
                val players = byTeam[it.id].orEmpty().sortedWith(BEST_FORM_FIRST)
                TeamForms(it, players, players.filter { p -> p.form?.eligible == true }.take(featuredPerTeam))
            }

        return DomainResult.Success(FixtureForms(fixture, teamForms(fixture.home), teamForms(fixture.away)))
    }

    /** 한 팀에서 뛴 한 선수의 폼, 최근 경기, 최근 경기 합산 통계 */
    fun findForPlayer(
        teamUid: String,
        playerUid: String,
    ): DomainResult<PlayerRecentForm, DomainFail> {
        val detail =
            store.findDetail(teamUid, playerUid)
                ?: return DomainResult.Fail(DomainFail.NotFound("PlayerForm", "$teamUid/$playerUid"))
        return DomainResult.Success(
            PlayerRecentForm(detail, RecentStatsSummary.of(detail.matches.map { it.minutes to it.stats })),
        )
    }

    private companion object {
        val BEST_FORM_FIRST =
            compareByDescending<SquadPlayer, Double?>(nullsFirst()) { it.form?.formScore }
                .thenByDescending { it.form != null }
                .thenBy { it.playerName }
                .thenBy { it.playerUid }
    }
}
