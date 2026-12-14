package com.footballay.core.infra.precheck.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.apisports.shared.config.ApiSportsProperties
import com.footballay.core.infra.precheck.source.apisports.ApiSportsPrecheckClient
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksClient
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.time.Clock

/**
 * provider별 RestClient는 bean으로 노출하지 않습니다.
 * `RestClient` 타입 bean이 여럿이 되면 기존 주입 지점이 모호해집니다.
 */
@Configuration
@EnableConfigurationProperties(PrecheckProperties::class)
class PrecheckConfig {
    @Bean
    fun sportmonksClient(
        properties: PrecheckProperties,
        objectMapper: ObjectMapper,
    ): SportmonksClient {
        val sm = properties.sportmonks
        val restClient =
            RestClient
                .builder()
                .baseUrl(sm.baseUrl)
                .requestFactory(requestFactory(properties.http))
                .defaultHeaders { headers ->
                    if (sm.apiToken.isNotBlank()) headers.set("Authorization", sm.apiToken)
                    headers.set("Accept", "application/json")
                }.build()
        return SportmonksClient(restClient, objectMapper, Clock.systemUTC())
    }

    /** 키·URL만 기존 `footballay.apisports` 설정에서 읽습니다. 비밀값 설정을 복제하지 않기 위해서입니다. */
    @Bean
    fun apiSportsPrecheckClient(
        properties: PrecheckProperties,
        apiSportsProperties: ApiSportsProperties,
        objectMapper: ObjectMapper,
    ): ApiSportsPrecheckClient {
        val restClient =
            RestClient
                .builder()
                .baseUrl("${apiSportsProperties.scheme}://${apiSportsProperties.url}")
                .requestFactory(requestFactory(properties.http))
                .defaultHeaders { headers ->
                    headers.set(
                        apiSportsProperties.headers.xRapidapiKeyName,
                        apiSportsProperties.headers.xRapidapiKeyValue,
                    )
                    headers.set("Accept", "application/json")
                }.build()
        return ApiSportsPrecheckClient(restClient, objectMapper, Clock.systemUTC())
    }

    private fun requestFactory(http: PrecheckProperties.Http) =
        SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(http.connectTimeout)
            setReadTimeout(http.readTimeout)
        }
}
