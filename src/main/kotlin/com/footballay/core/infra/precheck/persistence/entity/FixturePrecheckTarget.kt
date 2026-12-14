package com.footballay.core.infra.precheck.persistence.entity

import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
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
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/** 관리자가 짝지어 등록한 관측 대상. 팀명·킥오프는 두 후보 행에서 읽는다. */
@Entity
@Table(name = "fixture_precheck_target")
open class FixturePrecheckTarget(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "apisports_fixture_precheck_id", nullable = false)
    var apisportsFixture: FixturePrecheck,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sportmonks_fixture_precheck_id", nullable = false)
    var sportmonksFixture: FixturePrecheck,
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    var status: PrecheckTargetStatus = PrecheckTargetStatus.SCHEDULED,
    /** Evaluator가 다음 poll에서 이어받는 이전 상태(JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "state")
    var state: String? = null,
    @Column(name = "sm_call_count", nullable = false)
    var smCallCount: Int = 0,
    @Column(name = "as_call_count", nullable = false)
    var asCallCount: Int = 0,
    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var createdAt: Instant,
    @Column(name = "updated_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var updatedAt: Instant,
    /**
     * 판정 리포트(JSON). poller가 들고 있던 오래된 엔티티를 저장할 때 덮어쓰지 않도록
     * 엔티티로는 쓰지 않고 [com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository.updateReport]로만 씁니다.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "report", insertable = false, updatable = false)
    var report: String? = null,
    @Column(
        name = "report_computed_at",
        insertable = false,
        updatable = false,
        columnDefinition = "TIMESTAMP WITH TIME ZONE",
    )
    var reportComputedAt: Instant? = null,
)
