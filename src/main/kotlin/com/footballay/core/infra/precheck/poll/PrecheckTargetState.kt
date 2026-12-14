package com.footballay.core.infra.precheck.poll

import java.time.Instant

/**
 * target.state(JSON)에 이어 쓰는 진행 상태입니다. 판정(P4)이 붙기 전까지는 구간 전환에 필요한 것만 둡니다.
 * provider별 종료 관측 시각을 따로 두는 이유는 한쪽이 늦게 종료 처리하는 것 자체가 측정 대상이기 때문입니다.
 */
data class PrecheckTargetState(
    val smFinishedAt: Instant? = null,
    val asFinishedAt: Instant? = null,
    val liveEndedAt: Instant? = null,
    val liveEndReason: String? = null,
)
