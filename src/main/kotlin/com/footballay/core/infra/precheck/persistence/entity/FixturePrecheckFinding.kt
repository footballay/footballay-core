package com.footballay.core.infra.precheck.persistence.entity

import com.footballay.core.infra.precheck.model.PrecheckFindingKind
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
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/** 판정 결과 1건. (target, provider, kind, code, locationKey) 단위로 upsert한다. */
@Entity
@Table(name = "fixture_precheck_finding")
open class FixturePrecheckFinding(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_id", nullable = false)
    var target: FixturePrecheckTarget,
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    var provider: PrecheckProvider,
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    var kind: PrecheckFindingKind,
    @Column(name = "code", nullable = false)
    var code: String,
    /** 이슈 dedupe 키. 지표는 빈 문자열. */
    @Column(name = "location_key", nullable = false)
    var locationKey: String = "",
    /** 지표 값 또는 이슈 근거(JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "value")
    var value: String? = null,
    @Column(name = "first_seen_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var firstSeenAt: Instant,
    @Column(name = "last_seen_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var lastSeenAt: Instant,
    @Column(name = "occurrence_count", nullable = false)
    var occurrenceCount: Int = 1,
)
