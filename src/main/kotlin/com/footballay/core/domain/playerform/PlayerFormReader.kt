package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormDetail
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.SquadMember
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.TeamPlayerForm
import org.springframework.stereotype.Service
import java.time.Instant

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
    val team: CoreRef,
    val players: List<SquadPlayerForm>,
)

data class FixtureForms(
    val fixture: FixtureContext,
    val home: TeamForms?,
    val away: TeamForms?,
)

data class PlayerTeamForm(
    val detail: PlayerFormDetail,
    val recentStats: RecentStatsSummary,
)

/** @property forms 팀(클럽, 국가대표, 이전 팀)별 폼. 가장 최근에 뛴 팀이 먼저 옵니다. */
data class PlayerForms(
    val player: CoreRef,
    val forms: List<PlayerTeamForm>,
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
    private val nameLookup: CoreNameLookupPort,
    private val squadPort: SquadPort,
    private val store: PlayerFormStore,
) {
    /** 경기 양 팀 현재 선수단의 폼. 누구를 눈에 띄게 보여줄지는 화면이 정합니다. */
    fun findForFixture(fixtureUid: String): DomainResult<FixtureForms, DomainFail> {
        val fixture =
            fixtureContextPort.find(fixtureUid) ?: return DomainResult.Fail(DomainFail.NotFound("Fixture", fixtureUid))
        val teams = teamForms(listOfNotNull(fixture.home, fixture.away))
        return DomainResult.Success(
            FixtureForms(fixture, fixture.home?.let(teams::getValue), fixture.away?.let(teams::getValue)),
        )
    }

    /** 한 팀 현재 선수단의 폼 */
    fun findForTeam(teamUid: String): DomainResult<TeamForms, DomainFail> {
        val team = nameLookup.findTeam(teamUid) ?: return DomainResult.Fail(DomainFail.NotFound("Team", teamUid))
        return DomainResult.Success(teamForms(listOf(team)).getValue(team))
    }

    /** 한 선수의 팀별 폼. 최근 기간에 뛴 기록이 없으면 빈 목록입니다. */
    fun findForPlayer(playerUid: String): DomainResult<PlayerForms, DomainFail> {
        val player =
            nameLookup.findPlayer(playerUid) ?: return DomainResult.Fail(DomainFail.NotFound("Player", playerUid))
        val forms =
            store
                .findByPlayer(player.id)
                .sortedWith(LATEST_TEAM_FIRST)
                .map { PlayerTeamForm(it, RecentStatsSummary.of(it.matches.map { m -> m.minutes to m.stats })) }
        return DomainResult.Success(PlayerForms(player, forms))
    }

    /** 팀이 몇이든 선수단과 폼을 한 번씩만 읽습니다. */
    private fun teamForms(teams: List<CoreRef>): Map<CoreRef, TeamForms> {
        val teamIds = teams.map { it.id }
        val members = squadPort.findMembers(teamIds).groupBy { it.teamId }
        val forms = store.findByTeams(teamIds).associateBy { it.teamId to it.playerId }
        return teams.associateWith { team ->
            val players = members[team.id].orEmpty().map { squadPlayerForm(it, forms[it.teamId to it.playerId]) }
            TeamForms(team, players.sortedWith(BEST_FORM_FIRST))
        }
    }

    private fun squadPlayerForm(
        member: SquadMember,
        form: TeamPlayerForm?,
    ) = SquadPlayerForm(
        playerUid = member.playerUid,
        playerName = member.playerName,
        form = form?.form,
        recentStats = form?.let { RecentStatsSummary.of(it.matches.map { m -> m.minutes to m.stats }) },
        recentFixtureUids = form?.matches.orEmpty().mapNotNull { it.fixtureUid },
    )

    private companion object {
        val LATEST_TEAM_FIRST =
            compareByDescending<PlayerFormDetail, Instant?>(nullsFirst()) {
                it.matches.firstNotNullOfOrNull { m ->
                    m.fixture?.kickoff
                }
            }
                .thenBy { it.team.uid }

        val BEST_FORM_FIRST =
            compareByDescending<SquadPlayerForm, Double?>(nullsFirst()) { it.form?.formScore }
                .thenByDescending { it.form != null }
                .thenBy { it.playerName }
                .thenBy { it.playerUid }
    }
}
