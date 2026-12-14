package com.footballay.core.infra.precheck.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 비교할 리그 짝. migration에서 seed하고 별도 관리 화면은 두지 않는다. */
@Entity
@Table(name = "league_precheck")
open class LeaguePrecheck(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "name", nullable = false)
    var name: String,
    @Column(name = "sportmonks_league_id", nullable = false)
    var sportmonksLeagueId: Long,
    @Column(name = "sportmonks_season_id", nullable = false)
    var sportmonksSeasonId: Long,
    @Column(name = "apisports_league_id", nullable = false)
    var apisportsLeagueId: Long,
    @Column(name = "apisports_season", nullable = false)
    var apisportsSeason: Int,
)
