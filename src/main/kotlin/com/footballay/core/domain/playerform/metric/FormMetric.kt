package com.footballay.core.domain.playerform.metric

import com.footballay.core.domain.playerform.model.FormAppearance
import com.footballay.core.domain.playerform.model.Observation

/**
 * 최근 N경기 스탯 하나입니다. 폼 점수에는 들어가지 않고 `player_form.stats` 와 하이라이트에 씁니다.
 *
 * 새 지표는 이 인터페이스 구현 클래스를 Spring 빈으로 하나 추가하면 끝납니다. `stats` JSON 에 키가 하나 늘 뿐이라
 * 마이그레이션도 필요 없습니다. 잠깐 끄려면 yml 의 `disabled-metrics` 에 [key] 를 넣습니다.
 */
interface FormMetric {
    /** `stats` JSON 의 키. 한 번 정하면 바꾸지 않습니다 */
    val key: String

    val kind: Kind

    /** 낮을수록 좋은 지표면 true. 백분위 방향을 뒤집습니다 */
    val lowerIsBetter: Boolean get() = false

    /**
     * 한 경기의 관측값. 뛴 경기만 들어옵니다. 이 경기에서 관측할 수 없으면 null.
     * - [Kind.COUNT]: amount = 횟수, exposure = 출전 분
     * - [Kind.RATIO]: amount = 성공, exposure = 시도
     */
    fun observe(appearance: FormAppearance): Observation?

    enum class Kind { COUNT, RATIO }
}

/** 횟수 지표. 90분당 값으로 비교합니다. */
abstract class CountMetric(
    override val key: String,
    private val value: (FormAppearance) -> Int?,
) : FormMetric {
    override val kind = FormMetric.Kind.COUNT

    override fun observe(appearance: FormAppearance): Observation =
        Observation((value(appearance) ?: 0).toDouble(), appearance.minutes.toDouble())
}

/** 비율 지표. 성공 합 / 시도 합으로 비교합니다. 시도가 없는 경기는 빠집니다. */
abstract class RatioMetric(
    override val key: String,
    private val successes: (FormAppearance) -> Int?,
    private val attempts: (FormAppearance) -> Int?,
) : FormMetric {
    override val kind = FormMetric.Kind.RATIO

    override fun observe(appearance: FormAppearance): Observation? {
        val tries = attempts(appearance) ?: return null
        if (tries <= 0) return null
        val success = (successes(appearance) ?: 0).coerceIn(0, tries)
        return Observation(success.toDouble(), tries.toDouble())
    }
}
