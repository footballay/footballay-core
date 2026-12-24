package com.footballay.core.domain.playerform.port

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.MetricStat
import com.footballay.core.domain.playerform.model.PlayerForm
import java.time.Instant

/** 계산 재료를 읽는 창구. 지금은 ApiSports 테이블에서 읽습니다. */
interface FormSourcePort {
    /** 리그의 현재 시즌(`league_season_core.current`) id. 리그나 현재 시즌이 없으면 null */
    fun findCurrentSeasonId(leagueUid: String): Long?

    /** 스케줄 작업이 계산할 리그. 경기 수집(match collect)을 켠 리그입니다. */
    fun findRefreshTargetLeagueUids(): List<String>

    /** 리그 시즌의 종료 경기(FT/AET/PEN) 중 [kickoffBefore] 이전 경기의 선수 기록. 통계가 있는 출전만 옵니다. */
    fun load(
        leagueSeasonId: Long,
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

/** `player_form` 저장과 조회 */
interface PlayerFormStore {
    /**
     * 범위 하나의 결과를 통째로 교체합니다. 같은 범위를 다른 곳에서 교체하는 중이면 아무것도 하지 않고 false.
     */
    fun replace(
        scopeKey: String,
        forms: List<PlayerForm>,
        computedAt: Instant,
    ): Boolean

    /** 범위 안에서 팀으로 조회. 점수 높은 순 */
    fun findByTeams(
        scopeKey: String,
        teamIds: Collection<Long>,
    ): List<PlayerFormView>

    /** 선수 uid 로 조회. 선수가 가진 모든 범위 */
    fun findByPlayerUids(playerUids: Collection<String>): List<PlayerFormView>
}

/** 화면용 폼 한 줄. 선수·팀 이름은 조회 때 core 테이블과 조인해서 붙입니다. */
data class PlayerFormView(
    val scopeKey: String,
    val playerUid: String,
    val playerName: String,
    val teamId: Long,
    val teamUid: String,
    val teamName: String,
    val position: String,
    val formScore: Double,
    val avgRating: Double?,
    val games: Int,
    val minutes: Int,
    val eligible: Boolean,
    val stats: Map<String, MetricStat>,
    val computedAt: Instant,
)

/** 경기 → 리그·홈·원정 */
interface FixtureContextPort {
    fun find(fixtureUid: String): FixtureContext?
}

data class FixtureContext(
    val fixtureUid: String,
    val kickoff: Instant?,
    val leagueUid: String,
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
