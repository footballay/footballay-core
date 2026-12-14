package com.footballay.core.infra.precheck.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "footballay.precheck")
data class PrecheckProperties(
    val enabled: Boolean = false,
    val sportmonks: Sportmonks = Sportmonks(),
    val http: Http = Http(),
) {
    init {
        require(!enabled || sportmonks.apiToken.isNotBlank()) {
            "footballay.precheck.enabled=true 이면 footballay.precheck.sportmonks.api-token 이 필요합니다."
        }
    }

    data class Sportmonks(
        val apiToken: String = "",
        val baseUrl: String = "https://api.sportmonks.com/v3",
    ) {
        override fun toString(): String = "Sportmonks(apiToken=***, baseUrl=$baseUrl)"
    }

    /** 두 provider 호출에 같이 씁니다. */
    data class Http(
        val connectTimeout: Duration = Duration.ofSeconds(5),
        val readTimeout: Duration = Duration.ofSeconds(20),
    )
}
