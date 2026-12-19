package com.footballay.core.infra.scheduler.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

// Quartz 기반 스케줄 기능의 설정 메타데이터와 기본값을 제공합니다.
@ConfigurationProperties(prefix = "footballay.startup-match-job-cleanup")
class StartupMatchJobCleanupProperties {
    var enabled: Boolean = true

    companion object {
        const val PREFIX = "footballay.startup-match-job-cleanup"
        const val ENABLED = "enabled"
        const val ENABLED_PROPERTY = "$PREFIX.$ENABLED"
    }
}

@ConfigurationProperties(prefix = "footballay.fixture-schedule-update")
class FixtureScheduleUpdateProperties {
    var enabled: Boolean = true

    companion object {
        const val PREFIX = "footballay.fixture-schedule-update"
        const val ENABLED = "enabled"
        const val ENABLED_PROPERTY = "$PREFIX.$ENABLED"
    }
}

@ConfigurationProperties(prefix = "footballay.match-collect")
class MatchCollectProperties {
    var finishedScanner: FinishedScanner = FinishedScanner()

    class FinishedScanner {
        var enabled: Boolean = true
    }

    var recollect: Recollect = Recollect()

    /** 경기 종료 뒤 확정 데이터를 다시 받는 재수집. 킥오프 + [minAge] ~ 킥오프 + [maxAge] 사이 경기가 대상입니다. */
    class Recollect {
        var enabled: Boolean = true

        /** 유럽 경기가 없는 KST 07시, 19시. */
        var cron: String = "0 0 7,19 * * ?"
        var timeZone: String = "Asia/Seoul"
        var minAge: Duration = Duration.ofHours(24)
        var maxAge: Duration = Duration.ofDays(7)
    }

    companion object {
        const val PREFIX = "footballay.match-collect"
        const val FINISHED_SCANNER_ENABLED = "finished-scanner.enabled"
        const val FINISHED_SCANNER_ENABLED_PROPERTY = "$PREFIX.$FINISHED_SCANNER_ENABLED"
        const val RECOLLECT_ENABLED = "recollect.enabled"
    }
}
