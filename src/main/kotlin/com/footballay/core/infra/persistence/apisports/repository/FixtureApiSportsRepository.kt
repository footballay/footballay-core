package com.footballay.core.infra.persistence.apisports.repository

import com.footballay.core.infra.persistence.apisports.entity.FixtureApiSports
import com.footballay.core.infra.persistence.apisports.read.FixtureEventPlayerStatisticsRow
import com.footballay.core.infra.persistence.apisports.read.FixtureInfoTeamsRow
import com.footballay.core.infra.persistence.apisports.read.FixturePlayerStatisticsRow
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Repository
interface FixtureApiSportsRepository : JpaRepository<FixtureApiSports, Long> {
    fun existsByCore_Id(coreId: Long): Boolean

    fun existsByCore_Uid(coreUid: String): Boolean

    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixtureInfoTeamsRow(f, c, ht, ha, at, aa)
        FROM FixtureApiSports f
        JOIN f.core c
        LEFT JOIN c.homeTeam ht
        LEFT JOIN c.awayTeam at
        LEFT JOIN TeamApiSports ha ON ha.teamCore = ht
        LEFT JOIN TeamApiSports aa ON aa.teamCore = at
        WHERE c.uid = :coreUid
        """,
    )
    fun findInfoWithTeamsByCoreUid(
        @Param("coreUid") coreUid: String,
    ): FixtureInfoTeamsRow?

    @EntityGraph(attributePaths = ["core"])
    fun findByCoreUid(coreUid: String): FixtureApiSports?

    @Query("SELECT f FROM FixtureApiSports f JOIN f.core c WHERE c.uid = :coreUid")
    fun findByCoreUidWithJpql(
        @Param("coreUid") coreUid: String,
    ): FixtureApiSports?

    /** 시즌 외부 경기의 Core UID를 유지하고, 기존 매치 팀과 일정 팀의 정합성을 확인할 데이터를 조회합니다. */
    @EntityGraph(attributePaths = ["core", "homeTeam.teamApiSports", "awayTeam.teamApiSports"])
    fun findAllByApiIdIn(apiIds: List<Long>): List<FixtureApiSports>

    fun findByApiId(apiId: Long): FixtureApiSports?

    /**
     * Fixture 데이터 조회 (League+Season OR ApiId 기반)
     */
    @Query(
        """
        SELECT fas FROM FixtureApiSports fas
        JOIN FETCH fas.core fc
        LEFT JOIN FETCH fas.season lass
        LEFT JOIN FETCH lass.leagueApiSports las
        LEFT JOIN FETCH fas.venue vas
        WHERE (
            (las.apiId = :leagueApiId AND lass.seasonYear = :seasonYear)
            OR fas.apiId IN :fixtureApiIds
        )
    """,
    )
    fun findFixturesByLeagueSeasonOrApiIds(
        @Param("leagueApiId") leagueApiId: Long,
        @Param("seasonYear") seasonYear: Int,
        @Param("fixtureApiIds") fixtureApiIds: List<Long>,
    ): List<FixtureApiSports>

    /**
     * Fixture 데이터 조회 (League+Season 전용)
     * 기존 Core를 함께 조회하고 소속은 요청 시 확보한 시즌으로 갱신합니다.
     */
    @Query(
        """
        SELECT fas FROM FixtureApiSports fas
        JOIN FETCH fas.core fc
        LEFT JOIN FETCH fas.season lass
        LEFT JOIN FETCH lass.leagueApiSports las
        LEFT JOIN FETCH fas.venue vas
        WHERE (las.apiId = :leagueApiId AND lass.seasonYear = :seasonYear)
    """,
    )
    fun findFixturesByLeagueAndSeason(
        @Param("leagueApiId") leagueApiId: Long,
        @Param("seasonYear") seasonYear: Int,
    ): List<FixtureApiSports>

    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixtureEventPlayerStatisticsRow(f, ep, eps, ea, eas)
        FROM FixtureApiSports f
        JOIN FETCH f.core c 
        JOIN FETCH f.season s 
        LEFT JOIN FETCH f.venue v 
        LEFT JOIN FETCH f.events e 
        LEFT JOIN FETCH e.matchTeam em
        LEFT JOIN FETCH e.player ep
        LEFT JOIN FETCH ep.playerApiSports
        LEFT JOIN FETCH e.assist ea
        LEFT JOIN FETCH ea.playerApiSports
        LEFT JOIN ApiSportsMatchPlayerStatistics eps ON eps.matchPlayer = ep
        LEFT JOIN ApiSportsMatchPlayerStatistics eas ON eas.matchPlayer = ea
        WHERE f.apiId = :fixtureApiId
    """,
    )
    fun findEventsByFixtureApiId(fixtureApiId: Long): List<FixtureEventPlayerStatisticsRow>

    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixturePlayerStatisticsRow(f, hp, hps)
        FROM FixtureApiSports f
        LEFT JOIN FETCH f.homeTeam ht
        LEFT JOIN FETCH ht.teamStatistics 
        LEFT JOIN FETCH ht.players hp 
        LEFT JOIN FETCH hp.playerApiSports hpas 
        LEFT JOIN FETCH ht.teamApiSports tas 
        LEFT JOIN ApiSportsMatchPlayerStatistics hps ON hps.matchPlayer = hp
        WHERE f.apiId = :fixtureApiId
    """,
    )
    fun findFixtureHomeTeamLineupAndStats(fixtureApiId: Long): List<FixturePlayerStatisticsRow>

    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixturePlayerStatisticsRow(f, ap, aps)
        FROM FixtureApiSports f
        LEFT JOIN FETCH f.awayTeam at
        LEFT JOIN FETCH at.teamStatistics
        LEFT JOIN FETCH at.players ap
        LEFT JOIN FETCH ap.playerApiSports apas
        LEFT JOIN FETCH at.teamApiSports tas
        LEFT JOIN ApiSportsMatchPlayerStatistics aps ON aps.matchPlayer = ap
        WHERE f.apiId = :fixtureApiId
    """,
    )
    fun findFixtureAwayTeamLineupAndStats(fixtureApiId: Long): List<FixturePlayerStatisticsRow>

    /**
     * UID 기반 경기 이벤트 조회
     */
    @Query(
        """
        SELECT f FROM FixtureApiSports f
        JOIN FETCH f.core c
        JOIN FETCH f.season s
        LEFT JOIN FETCH f.venue v
        LEFT JOIN FETCH f.events e
        LEFT JOIN FETCH e.matchTeam em
        LEFT JOIN FETCH e.player ep
        LEFT JOIN FETCH e.assist ea
        WHERE c.uid = :fixtureUid
    """,
    )
    fun findEventsByFixtureUid(fixtureUid: String): FixtureApiSports?

    /**
     * UID 기반 홈팀 라인업 및 통계 조회
     * Core UID 조회를 시작점으로 두고 제공자 경기와 필요한 통계를 함께 가져옵니다.
     */
    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixturePlayerStatisticsRow(f, hp, hps)
        FROM FixtureCore c
        JOIN FixtureApiSports f ON f.core = c
        LEFT JOIN FETCH f.homeTeam ht
        LEFT JOIN FETCH ht.teamStatistics
        LEFT JOIN FETCH ht.players hp
        LEFT JOIN FETCH hp.playerApiSports hpas
        LEFT JOIN FETCH hpas.playerCore
        LEFT JOIN FETCH ht.teamApiSports tas
        LEFT JOIN FETCH tas.teamCore
        LEFT JOIN ApiSportsMatchPlayerStatistics hps ON hps.matchPlayer = hp
        WHERE c.uid = :fixtureUid
    """,
    )
    fun findFixtureHomeTeamLineupAndStatsByUid(fixtureUid: String): List<FixturePlayerStatisticsRow>

    /**
     * UID 기반 원정팀 라인업 및 통계 조회
     * Core UID 조회를 시작점으로 두고 제공자 경기와 필요한 통계를 함께 가져옵니다.
     */
    @Query(
        """
        SELECT new com.footballay.core.infra.persistence.apisports.read.FixturePlayerStatisticsRow(f, ap, aps)
        FROM FixtureCore c
        JOIN FixtureApiSports f ON f.core = c
        LEFT JOIN FETCH f.awayTeam at
        LEFT JOIN FETCH at.teamStatistics
        LEFT JOIN FETCH at.players ap
        LEFT JOIN FETCH ap.playerApiSports apas
        LEFT JOIN FETCH apas.playerCore
        LEFT JOIN FETCH at.teamApiSports tas
        LEFT JOIN FETCH tas.teamCore
        LEFT JOIN ApiSportsMatchPlayerStatistics aps ON aps.matchPlayer = ap
        WHERE c.uid = :fixtureUid
    """,
    )
    fun findFixtureAwayTeamLineupAndStatsByUid(fixtureUid: String): List<FixturePlayerStatisticsRow>

    /**
     * UID 기반 홈팀 라인업 전용 조회 (통계 제외 - 가벼운 쿼리)
     */
    @Query(
        """
        SELECT f FROM FixtureApiSports f
        LEFT JOIN FETCH f.homeTeam ht
        LEFT JOIN FETCH ht.players hp
        LEFT JOIN FETCH hp.playerApiSports hpas
        LEFT JOIN FETCH hpas.playerCore
        LEFT JOIN FETCH ht.teamApiSports tas
        LEFT JOIN FETCH tas.teamCore
        WHERE f.core.uid = :fixtureUid
    """,
    )
    fun findFixtureHomeTeamLineupByUid(fixtureUid: String): FixtureApiSports?

    /**
     * UID 기반 원정팀 라인업 전용 조회 (통계 제외 - 가벼운 쿼리)
     */
    @Query(
        """
        SELECT f FROM FixtureApiSports f
        LEFT JOIN FETCH f.awayTeam at
        LEFT JOIN FETCH at.players ap
        LEFT JOIN FETCH ap.playerApiSports apas
        LEFT JOIN FETCH apas.playerCore
        LEFT JOIN FETCH at.teamApiSports tas
        LEFT JOIN FETCH tas.teamCore
        WHERE f.core.uid = :fixtureUid
    """,
    )
    fun findFixtureAwayTeamLineupByUid(fixtureUid: String): FixtureApiSports?
}
