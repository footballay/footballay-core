package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.model.PlayerFormSettings
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 선수 폼 설정. 값의 뜻은 [PlayerFormSettings] 를 봅니다.
 *
 * ```yaml
 * footballay:
 *   player-form:
 *     min-minutes: 20
 *     disabled-metrics: [dribbles]
 *     job:
 *       cron: "0 30 7,19 * * ?"
 *       time-zone: Asia/Seoul
 * ```
 */
@ConfigurationProperties(prefix = PlayerFormProperties.PREFIX)
class PlayerFormProperties {
    var window: Int = 5
    var minMinutes: Int = 20
    var minGames: Int = 2
    var provisionalHours: Long = 24
    var staleTeamDays: Long = 45
    var disabledMetrics: Set<String> = emptySet()
    var highlightPercentile: Double = 90.0
    var job: Job = Job()

    class Job {
        var enabled: Boolean = true

        /** 경기 재수집(KST 07시, 19시) 30분 뒤. `footballay.match-collect.recollect.cron` 과 같이 바꿉니다. */
        var cron: String = "0 30 7,19 * * ?"
        var timeZone: String = "Asia/Seoul"
    }

    fun toSettings() =
        PlayerFormSettings(
            window = window,
            minMinutes = minMinutes,
            minGames = minGames,
            provisionalHours = provisionalHours,
            staleTeamDays = staleTeamDays,
            disabledMetrics = disabledMetrics,
            highlightPercentile = highlightPercentile,
        )

    companion object {
        const val PREFIX = "footballay.player-form"
        const val JOB_ENABLED = "job.enabled"
    }
}

@Configuration
@EnableConfigurationProperties(PlayerFormProperties::class)
class PlayerFormConfig {
    @Bean
    fun playerFormSettings(properties: PlayerFormProperties): PlayerFormSettings = properties.toSettings()
}
