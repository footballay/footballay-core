package com.footballay.core.domain.playerform

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.model.Observation
import com.footballay.core.domain.playerform.model.PlayerFormSettings
import com.footballay.core.domain.playerform.model.RecentStatsSummary
import com.footballay.core.domain.playerform.model.rounded
import com.footballay.core.domain.playerform.model.total
import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.domain.playerform.port.FixtureContext
import com.footballay.core.domain.playerform.port.FixtureContextPort
import com.footballay.core.domain.playerform.port.FormSummary
import com.footballay.core.domain.playerform.port.PlayerFormStore
import com.footballay.core.domain.playerform.port.RecentMatch
import com.footballay.core.domain.playerform.port.SquadPort
import com.footballay.core.domain.playerform.port.StoredForm
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * 한 대회의 폼과 그 근거입니다.
 *
 * @property matches 계산에 쓴 그 대회 경기. 최신순
 */
data class LeagueForm(
    val league: CoreRef,
    val form: FormSummary,
    val recentStats: RecentStatsSummary,
    val matches: List<RecentMatch>,
)

/**
 * 대회를 가리지 않은 최근 경기 기록입니다. 한 팀 안에서만 모으므로 클럽과 국가대표는 섞이지 않습니다.
 *
 * 폼 점수는 없습니다. 점수는 같은 대회 선수끼리 비교한 값이라 여러 대회를 섞으면 비교 대상이 없습니다.
 *
 * @property avgRating 출전 시간 가중 평균 평점
 * @property matches 최신순
 */
data class OverallRecord(
    val games: Int,
    val minutes: Int,
    val avgRating: Double?,
    val recentStats: RecentStatsSummary,
    val matches: List<RecentMatch>,
)

/**
 * 현재 선수단의 선수 한 명과 그 팀에서의 폼입니다.
 *
 * @property overall 최근 기간에 이 팀에서 뛴 기록이 없으면 null
 * @property forms 대회별 폼. 가장 최근에 뛴 대회가 먼저이고, 뛴 기록이 없으면 비어 있습니다.
 */
data class SquadPlayerForms(
    val playerUid: String,
    val playerName: String,
    val overall: OverallRecord?,
    val forms: List<LeagueForm>,
)

/** @property players 현재 선수단 전원. 이름순입니다. 어느 대회 점수로 줄 세울지는 화면이 정합니다. */
data class TeamForms(
    val team: CoreRef,
    val players: List<SquadPlayerForms>,
)

data class FixtureForms(
    val fixture: FixtureContext,
    val home: TeamForms?,
    val away: TeamForms?,
)

/** @property forms 대회별 폼. 가장 최근에 뛴 대회가 먼저 옵니다. */
data class PlayerTeamForms(
    val team: CoreRef,
    val overall: OverallRecord,
    val forms: List<LeagueForm>,
)

/** @property teams 팀(클럽, 국가대표, 이전 팀)별 폼. 가장 최근에 뛴 팀이 먼저 옵니다. */
data class PlayerForms(
    val player: CoreRef,
    val teams: List<PlayerTeamForms>,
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
    private val settings: PlayerFormSettings,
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

    /** 한 선수의 팀별, 대회별 폼. 최근 기간에 뛴 기록이 없으면 빈 목록입니다. */
    fun findForPlayer(playerUid: String): DomainResult<PlayerForms, DomainFail> {
        val player =
            nameLookup.findPlayer(playerUid) ?: return DomainResult.Fail(DomainFail.NotFound("Player", playerUid))
        val teams =
            store
                .findByPlayer(player.id)
                .groupBy { it.team }
                .map { (team, stored) -> PlayerTeamForms(team, overall(stored), leagueForms(stored)) }
                .sortedWith(compareBy(LATEST_FIRST) { it.overall.matches.first() })
        return DomainResult.Success(PlayerForms(player, teams))
    }

    /** 팀이 몇이든 선수단과 폼을 한 번씩만 읽습니다. */
    private fun teamForms(teams: List<CoreRef>): Map<CoreRef, TeamForms> {
        val teamIds = teams.map { it.id }
        val members = squadPort.findMembers(teamIds).groupBy { it.teamId }
        val forms = store.findByTeams(teamIds).groupBy { it.team.id to it.playerId }
        return teams.associateWith { team ->
            val players =
                members[team.id].orEmpty().map { member ->
                    val stored = forms[member.teamId to member.playerId]
                    SquadPlayerForms(
                        playerUid = member.playerUid,
                        playerName = member.playerName,
                        overall = stored?.let(::overall),
                        forms = stored?.let(::leagueForms).orEmpty(),
                    )
                }
            TeamForms(team, players.sortedWith(compareBy({ it.playerName }, { it.playerUid })))
        }
    }

    private fun leagueForms(stored: List<StoredForm>): List<LeagueForm> =
        stored
            .map { LeagueForm(it.league, it.form, summarize(it.matches), it.matches) }
            .sortedWith(compareBy(LATEST_FIRST) { it.matches.first() })

    /**
     * 대회마다 최근 [PlayerFormSettings.window] 경기를 저장하므로, 전체에서 최근 [PlayerFormSettings.window] 경기는 늘 그 안에 있습니다.
     *
     * @param stored 한 팀에서 뛴 한 선수의 대회별 폼 전부
     */
    private fun overall(stored: List<StoredForm>): OverallRecord {
        val matches = stored.flatMap { it.matches }.sortedWith(LATEST_FIRST).take(settings.window)
        return OverallRecord(
            games = matches.size,
            minutes = matches.sumOf { it.minutes },
            avgRating = matches.mapNotNull { Observation.ofRating(it.rating, it.minutes) }.total().rate?.rounded(3),
            recentStats = summarize(matches),
            matches = matches,
        )
    }

    private fun summarize(matches: List<RecentMatch>) = RecentStatsSummary.of(matches.map { it.minutes to it.stats })

    private companion object {
        /** 계산 뒤에 삭제된 경기는 날짜를 알 수 없어 맨 뒤로 갑니다. */
        val LATEST_FIRST =
            compareByDescending<RecentMatch, Instant?>(nullsFirst()) { it.fixture?.kickoff }
                .thenByDescending(nullsFirst()) { it.fixture?.fixtureUid }
    }
}
