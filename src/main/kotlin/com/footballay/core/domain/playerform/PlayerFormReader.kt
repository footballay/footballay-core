package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormDetail
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.TeamRef
import org.springframework.stereotype.Service

/**
 * 현재 선수단의 선수 한 명과 그 팀에서의 폼입니다.
 *
 * @property form 최근 기간에 이 팀에서 뛴 기록이 없으면 null
 * @property recentStats 최근 경기 합산 통계. [form] 이 없으면 null
 * @property recentFixtureUids 계산에 쓴 경기. 최신순이며, 그 뒤 삭제된 경기는 빠집니다.
 */
data class SquadPlayerForm(
    val playerUid: String,
    val playerName: String,
    val form: FormSummary?,
    val recentStats: RecentStatsSummary?,
    val recentFixtureUids: List<String>,
)

/** @property players 현재 선수단 전원. 폼 점수 높은 순이고, 노출 기준 미달 선수와 폼이 없는 선수가 그 뒤에 옵니다. */
data class TeamForms(
    val team: TeamRef,
    val players: List<SquadPlayerForm>,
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

/**
 * 폼 조회입니다. 점수를 다시 계산하지 않고 저장된 결과만 읽습니다.
 *
 * 경기, 선수단, 폼은 서로를 모르는 포트에서 따로 읽고 여기서 (팀, 선수)로 합칩니다. 선수에게 붙일 정보가 늘면
 * (예: 부상·결장) 포트를 하나 더해 여기서 합칩니다.
 */
@Service
class PlayerFormReader(
    private val fixtureContextPort: FixtureContextPort,
    private val squadPort: SquadPort,
    private val store: PlayerFormStore,
) {
    /** 경기 양 팀 현재 선수단의 폼. 누구를 눈에 띄게 보여줄지는 화면이 정합니다. */
    fun findForFixture(fixtureUid: String): DomainResult<FixtureForms, DomainFail> {
        val fixture =
            fixtureContextPort.find(fixtureUid) ?: return DomainResult.Fail(DomainFail.NotFound("Fixture", fixtureUid))
        val teamIds = listOfNotNull(fixture.home, fixture.away).map { it.id }
        val members = squadPort.findMembers(teamIds).groupBy { it.teamId }
        val forms = store.findByTeams(teamIds).associateBy { it.teamId to it.playerId }

        fun teamForms(team: TeamRef?) =
            team?.let {
                val players =
                    members[it.id].orEmpty().map { member ->
                        val form = forms[member.teamId to member.playerId]
                        SquadPlayerForm(
                            playerUid = member.playerUid,
                            playerName = member.playerName,
                            form = form?.form,
                            recentStats =
                                form?.let { f ->
                                    RecentStatsSummary.of(
                                        f.matches.map { m ->
                                            m.minutes to
                                                m.stats
                                        },
                                    )
                                },
                            recentFixtureUids = form?.matches.orEmpty().mapNotNull { m -> m.fixtureUid },
                        )
                    }
                TeamForms(it, players.sortedWith(BEST_FORM_FIRST))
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
            compareByDescending<SquadPlayerForm, Double?>(nullsFirst()) { it.form?.formScore }
                .thenByDescending { it.form != null }
                .thenBy { it.playerName }
                .thenBy { it.playerUid }
    }
}
