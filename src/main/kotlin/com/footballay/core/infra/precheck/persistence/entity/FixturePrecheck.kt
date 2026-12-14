package com.footballay.core.infra.precheck.persistence.entity

import com.footballay.core.infra.precheck.model.PrecheckProvider
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

/**
 * provider별 후보 경기 1개.
 * 후보 갱신은 (provider, providerFixtureId) 기준 upsert만 한다. target이 가리키는 행이 사라지지 않도록 지우지 않는다.
 */
@Entity
@Table(name = "fixture_precheck")
open class FixturePrecheck(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "league_precheck_id", nullable = false)
    var league: LeaguePrecheck,
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    var provider: PrecheckProvider,
    @Column(name = "provider_fixture_id", nullable = false)
    var providerFixtureId: Long,
    @Column(name = "kickoff_at", columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var kickoffAt: Instant? = null,
    @Column(name = "home_team_name")
    var homeTeamName: String? = null,
    @Column(name = "away_team_name")
    var awayTeamName: String? = null,
    @Column(name = "fetched_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var fetchedAt: Instant,
)
