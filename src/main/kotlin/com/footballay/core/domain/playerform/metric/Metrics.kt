package com.footballay.core.domain.playerform.metric

import org.springframework.stereotype.Component

// 지표 하나 = 클래스 하나. 블록(blocks)은 수비 지표로서 의미가 약하다고 판단해 넣지 않았습니다.

@Component
class GoalsMetric : CountMetric("goals", { it.goals })

@Component
class AssistsMetric : CountMetric("assists", { it.assists })

/** 선수 `shots.total` = 유효 + 빗나감. 막힌 슈팅은 들어가지 않습니다(팀 Total Shots 와 다름). */
@Component
class ShotsMetric : CountMetric("shots", { it.shotsTotal })

@Component
class ShotsOnTargetMetric : CountMetric("shots_on_target", { it.shotsOnTarget })

@Component
class KeyPassesMetric : CountMetric("key_passes", { it.keyPasses })

@Component
class TacklesMetric : CountMetric("tackles", { it.tackles })

@Component
class InterceptionsMetric : CountMetric("interceptions", { it.interceptions })

@Component
class DribblesMetric : CountMetric("dribbles", { it.dribblesSuccess })

@Component
class SavesMetric : CountMetric("saves", { it.saves })

@Component
class PassAccuracyMetric : RatioMetric("pass_accuracy", { it.passesAccurate }, { it.passesTotal })

@Component
class DuelWinRateMetric : RatioMetric("duel_win_rate", { it.duelsWon }, { it.duelsTotal })
