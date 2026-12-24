package com.footballay.core.infra.persistence.core.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.math.BigDecimal
import java.time.Instant

/**
 * `player_form` 스키마 선언용 엔티티입니다. 운영 스키마는 V20 migration 이 만들고, 이 엔티티는 ddl-auto 를 쓰는
 * local/dev/test 에서 같은 테이블이 생기게 하려고 둡니다.
 *
 * 읽기와 쓰기는 [com.footballay.core.infra.playerform.JdbcPlayerFormStore] 로만 합니다. 선수·팀은 연관(@ManyToOne) 없이 id 만 들고 있습니다.
 * core 삭제나 병합으로 가리키는 행이 사라져도 이 테이블을 읽을 때 예외가 나지 않게 하려는 것입니다.
 */
@Entity
@Table(
    name = "player_form",
    uniqueConstraints = [
        UniqueConstraint(
            name = "uc_player_form_scope_player",
            columnNames = ["scope_key", "player_core_id"],
        ),
    ],
    indexes = [
        Index(name = "idx_player_form_player", columnList = "player_core_id"),
        Index(name = "idx_player_form_scope_team", columnList = "scope_key,team_core_id"),
        Index(name = "idx_player_form_scope_score", columnList = "scope_key,form_score"),
    ],
)
class PlayerFormEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "scope_key", nullable = false, length = 64)
    var scopeKey: String,
    @Column(name = "player_core_id", nullable = false)
    var playerCoreId: Long,
    @Column(name = "team_core_id", nullable = false)
    var teamCoreId: Long,
    @Column(name = "position", nullable = false, length = 1)
    var position: String,
    @Column(name = "form_score", nullable = false, precision = 5, scale = 2)
    var formScore: BigDecimal,
    @Column(name = "avg_rating", precision = 4, scale = 2)
    var avgRating: BigDecimal? = null,
    @Column(name = "games", nullable = false)
    var games: Int,
    @Column(name = "minutes", nullable = false)
    var minutes: Int,
    @Column(name = "eligible", nullable = false)
    var eligible: Boolean,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "stats", nullable = false)
    var stats: String,
    @Column(name = "computed_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var computedAt: Instant,
)
