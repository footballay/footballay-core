package com.footballay.core.infra.persistence.core.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.io.Serializable
import java.math.BigDecimal

/**
 * `player_form` 스키마 선언용 엔티티입니다. 운영 스키마는 V20 migration 이 만들고, 이 엔티티는 ddl-auto 를 쓰는
 * local/dev/test 에서 같은 테이블이 생기게 하려고 둡니다.
 *
 * 읽기와 쓰기는 [com.footballay.core.infra.playerform.JdbcPlayerFormStore] 로만 합니다. 선수·팀·대회는 연관(@ManyToOne) 없이
 * id 만 들고 있습니다. core 삭제나 병합으로 가리키는 행이 사라져도 이 테이블을 읽을 때 예외가 나지 않게 하려는 것입니다.
 */
@Entity
@IdClass(PlayerFormId::class)
@Table(name = "player_form")
class PlayerFormEntity(
    @Id
    @Column(name = "team_core_id")
    var teamCoreId: Long,
    @Id
    @Column(name = "player_core_id")
    var playerCoreId: Long,
    @Id
    @Column(name = "league_core_id")
    var leagueCoreId: Long,
    @Column(name = "position", nullable = false, length = 1)
    var position: String,
    @Column(name = "form_score", precision = 5, scale = 2)
    var formScore: BigDecimal? = null,
    @Column(name = "avg_rating", precision = 5, scale = 3)
    var avgRating: BigDecimal? = null,
    @Column(name = "adjusted_rating", precision = 5, scale = 3)
    var adjustedRating: BigDecimal? = null,
    @Column(name = "games", nullable = false)
    var games: Int,
    @Column(name = "qualifying_games", nullable = false)
    var qualifyingGames: Int,
    @Column(name = "minutes", nullable = false)
    var minutes: Int,
    @Column(name = "eligible", nullable = false)
    var eligible: Boolean,
)

data class PlayerFormId(
    var teamCoreId: Long = 0,
    var playerCoreId: Long = 0,
    var leagueCoreId: Long = 0,
) : Serializable
