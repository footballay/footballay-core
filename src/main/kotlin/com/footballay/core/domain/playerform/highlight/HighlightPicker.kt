package com.footballay.core.domain.playerform.highlight

import com.footballay.core.domain.playerform.model.MetricStat

/** 화면에 붙일 근거 한 줄. 예: 슈팅 90분당 3.1, 같은 포지션 상위 4% */
data class Highlight(
    val metric: String,
    val pct: Double,
    val stat: MetricStat,
)

/**
 * 저장된 `stats` 에서 보여줄 근거를 고릅니다. 고르는 규칙은 읽을 때 적용되므로 바꿔도 재계산이 필요 없습니다.
 *
 * 백분위가 [minPercentile] 이상인 지표를 높은 순으로 [limit] 개까지 고릅니다. 비율 지표는 시도가 [minAttempts] 미만이면
 * 우연이 커서 뺍니다.
 */
object HighlightPicker {
    fun pick(
        stats: Map<String, MetricStat>,
        minPercentile: Double,
        limit: Int = 2,
        minAttempts: Int = 10,
    ): List<Highlight> =
        stats
            .mapNotNull { (metric, stat) ->
                val pct = stat.pct ?: return@mapNotNull null
                if (pct < minPercentile || stat.total <= 0) return@mapNotNull null
                if (stat.attempts != null && stat.attempts < minAttempts) return@mapNotNull null
                Highlight(metric, pct, stat)
            }.sortedWith(compareByDescending<Highlight> { it.pct }.thenBy { it.metric })
            .take(limit)
}
