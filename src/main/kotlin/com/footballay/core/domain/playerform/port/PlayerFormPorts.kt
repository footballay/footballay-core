package com.footballay.core.domain.playerform.port

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.FormChanges
import com.footballay.core.domain.playerform.model.MatchStats
import com.footballay.core.domain.playerform.model.PlayerForm
import java.time.Instant

/** 계산 재료를 읽는 창구. 지금은 ApiSports 테이블에서 읽습니다. */
interface FormSourcePort {
    /** 대회를 가리지 않고 [kickoffFrom] 이상 [kickoffBefore] 미만의 종료 경기(FT/AET/PEN) 출전 기록. 통계가 있는 출전만 옵니다. */
    fun load(
        kickoffFrom: Instant,
        kickoffBefore: Instant,
    ): FormSource
}

/**
 * @property unlinkedRows 선수 통계는 있지만 ApiSports 선수가 `player_core` 에 연결되지 않아 빠진 행 수
 */
data class FormSource(
    val appearances: List<FormAppearance>,
    val unlinkedRows: Int,
)

/** 계산 결과(`player_form`, `player_recent_match_stats`) 저장과 조회 */
interface PlayerFormStore {
    /**
     * 다시 계산을 한 번에 하나만 하도록 잠그고, [work] 를 한 트랜잭션으로 실행합니다. 이미 실행 중이면 [work] 를 부르지 않고 null.
     *
     * 원본 읽기부터 저장까지 [work] 안에서 해야 먼저 읽은 오래된 결과가 새 결과를 덮는 일이 없습니다.
     */
    fun <T : Any> exclusively(work: () -> T): T?

    /** 전체 결과를 [forms] 와 같게 맞춥니다. 바뀐 행만 쓰고, 결과에서 빠진 행은 지웁니다. [exclusively] 안에서 부릅니다. */
    fun sync(forms: List<PlayerForm>): FormChanges

    /** 팀들에 저장된 폼과 계산에 쓴 경기. 지금은 팀을 떠난 선수의 폼도 들어 있으므로 현재 선수단은 [SquadPort] 로 정합니다. */
    fun findByTeams(teamIds: Collection<Long>): List<TeamPlayerForm>

    /** 한 팀에서 뛴 한 선수의 폼과 계산에 쓴 경기. 계산된 적이 없으면 null */
    fun findDetail(
        teamUid: String,
        playerUid: String,
    ): PlayerFormDetail?
}

data class FormSummary(
    val position: String,
    val formScore: Double?,
    val avgRating: Double?,
    val adjustedRating: Double?,
    val games: Int,
    val qualifyingGames: Int,
    val minutes: Int,
    val eligible: Boolean,
)

/** @property matches 계산에 쓴 경기. 최신순 */
data class TeamPlayerForm(
    val teamId: Long,
    val playerId: Long,
    val form: FormSummary,
    val matches: List<FormMatch>,
)

/** @property fixtureUid 계산 뒤에 경기가 core 에서 사라졌으면 null */
data class FormMatch(
    val fixtureUid: String?,
    val minutes: Int,
    val stats: MatchStats,
)

data class PlayerFormDetail(
    val playerUid: String,
    val playerName: String,
    val teamUid: String,
    val teamName: String,
    val form: FormSummary,
    val matches: List<RecentMatch>,
)

/** @property fixture 경기 정보. 계산 뒤에 경기가 core 에서 사라졌으면 null 이고, 통계는 남아 있습니다. */
data class RecentMatch(
    val fixture: RecentFixture?,
    val minutes: Int,
    val rating: Double?,
    val stats: MatchStats,
)

data class RecentFixture(
    val fixtureUid: String,
    val kickoff: Instant?,
    val leagueName: String?,
    val homeTeamName: String?,
    val awayTeamName: String?,
    val goalsHome: Int?,
    val goalsAway: Int?,
)

/** 팀 → 현재 선수단 */
interface SquadPort {
    /** 선수단에 등록된 선수. 팀마다 한 선수는 한 번만 나옵니다. */
    fun findMembers(teamIds: Collection<Long>): List<SquadMember>
}

data class SquadMember(
    val teamId: Long,
    val playerId: Long,
    val playerUid: String,
    val playerName: String,
)

/** 경기 → 홈·원정 */
interface FixtureContextPort {
    fun find(fixtureUid: String): FixtureContext?
}

data class FixtureContext(
    val fixtureUid: String,
    val kickoff: Instant?,
    val home: TeamRef?,
    val away: TeamRef?,
)

data class TeamRef(
    val id: Long,
    val uid: String,
    val name: String,
)

/** core 선수·팀 id → uid·이름. 미리보기처럼 저장 전 결과에 이름을 붙일 때 씁니다. */
interface CoreNameLookupPort {
    fun findPlayers(ids: Collection<Long>): Map<Long, CoreRef>

    fun findTeams(ids: Collection<Long>): Map<Long, CoreRef>
}

data class CoreRef(
    val id: Long,
    val uid: String,
    val name: String,
)
