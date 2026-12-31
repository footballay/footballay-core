package com.footballay.core.infra.persistence.core.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.io.Serializable
import java.math.BigDecimal

/** `player_recent_match_stats` 스키마 선언용 엔티티입니다. 두는 이유와 읽고 쓰는 방법은 [PlayerFormEntity] 와 같습니다. */
@Entity
@IdClass(PlayerRecentMatchStatsId::class)
@Table(name = "player_recent_match_stats")
class PlayerRecentMatchStatsEntity(
    @Id
    @Column(name = "team_core_id")
    var teamCoreId: Long,
    @Id
    @Column(name = "player_core_id")
    var playerCoreId: Long,
    @Id
    @Column(name = "fixture_core_id")
    var fixtureCoreId: Long,
    @Column(name = "league_core_id", nullable = false)
    var leagueCoreId: Long,
    @Column(name = "recent_order", nullable = false)
    var recentOrder: Int,
    @Column(name = "minutes", nullable = false)
    var minutes: Int,
    @Column(name = "rating", precision = 5, scale = 3)
    var rating: BigDecimal? = null,
    @Column(name = "goals")
    var goals: Int? = null,
    @Column(name = "assists")
    var assists: Int? = null,
    @Column(name = "shots")
    var shots: Int? = null,
    @Column(name = "shots_on_target")
    var shotsOnTarget: Int? = null,
    @Column(name = "key_passes")
    var keyPasses: Int? = null,
    @Column(name = "tackles")
    var tackles: Int? = null,
    @Column(name = "interceptions")
    var interceptions: Int? = null,
    @Column(name = "dribbles")
    var dribbles: Int? = null,
    @Column(name = "saves")
    var saves: Int? = null,
    @Column(name = "fouls")
    var fouls: Int? = null,
    @Column(name = "passes_completed")
    var passesCompleted: Int? = null,
    @Column(name = "passes_attempted")
    var passesAttempted: Int? = null,
    @Column(name = "duels_won")
    var duelsWon: Int? = null,
    @Column(name = "duels_total")
    var duelsTotal: Int? = null,
)

data class PlayerRecentMatchStatsId(
    var teamCoreId: Long = 0,
    var playerCoreId: Long = 0,
    var fixtureCoreId: Long = 0,
) : Serializable
