package com.footballay.core.infra.precheck.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksClient
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.time.Clock

@Configuration
@EnableConfigurationProperties(PrecheckProperties::class)
class PrecheckConfig {
    /**
     * Sportmonks 전용 RestClient는 bean으로 노출하지 않습니다.
     * `RestClient` 타입 bean이 둘이 되면 기존 주입 지점이 모호해집니다.
     */
    @Bean
    fun sportmonksClient(
        properties: PrecheckProperties,
        objectMapper: ObjectMapper,
    ): SportmonksClient {
        val sm = properties.sportmonks
        val requestFactory =
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(sm.connectTimeout)
                setReadTimeout(sm.readTimeout)
            }
        val restClient =
            RestClient
                .builder()
                .baseUrl(sm.baseUrl)
                .requestFactory(requestFactory)
                .defaultHeaders { headers ->
                    if (sm.apiToken.isNotBlank()) headers.set("Authorization", sm.apiToken)
                    headers.set("Accept", "application/json")
                }.build()
        return SportmonksClient(restClient, objectMapper, Clock.systemUTC())
    }
}
