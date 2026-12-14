package com.footballay.core.infra.precheck.persistence.entity

import com.footballay.core.infra.precheck.model.PrecheckPhase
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

/** provider 호출 1회. 내용이 바뀌지 않은 호출도 정체 계산의 입력이라 모두 남긴다. */
@Entity
@Table(name = "fixture_precheck_poll")
open class FixturePrecheckPoll(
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
    @Column(name = "phase", nullable = false)
    var phase: PrecheckPhase,
    @Column(name = "requested_at", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    var requestedAt: Instant,
    @Column(name = "duration_ms")
    var durationMs: Int? = null,
    @Column(name = "http_status")
    var httpStatus: Int? = null,
    @Column(name = "error_code")
    var errorCode: String? = null,
    /** Sportmonks 응답의 rate_limit.remaining. ApiSports는 null. */
    @Column(name = "rate_limit_remaining")
    var rateLimitRemaining: Int? = null,
    @Column(name = "content_hash")
    var contentHash: String? = null,
    @Column(name = "changed", nullable = false)
    var changed: Boolean = false,
    @Column(name = "raw_object_key")
    var rawObjectKey: String? = null,
    /** 목록 화면용 요약(JSON): 상태, minute, 스코어, 이벤트 수 등. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "summary")
    var summary: String? = null,
    /**
     * 응답 원문 gzip. raw 저장소(S3)가 꺼진 환경에서도 경기 데이터를 잃지 않으려고 DB에 둡니다.
     * 목록 조회는 projection으로 이 컬럼을 읽지 않습니다.
     */
    @Column(name = "raw_gzip")
    var rawGzip: ByteArray? = null,
)
