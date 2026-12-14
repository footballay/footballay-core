package com.footballay.core.infra.precheck.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.apisports.shared.config.ApiSportsProperties
import com.footballay.core.infra.dataquality.config.DataQualityProperties
import com.footballay.core.infra.dataquality.config.StorageType
import com.footballay.core.infra.precheck.raw.DisabledPrecheckRawStore
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.raw.S3PrecheckRawStore
import com.footballay.core.infra.precheck.source.apisports.ApiSportsPrecheckClient
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksClient
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import software.amazon.awssdk.services.s3.S3Client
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

    /**
     * precheck를 켰는데 S3 원문 저장소가 없으면 기동을 막습니다. 원문 없이 poll만 쌓이면 판정을 할 수 없기 때문입니다.
     * precheck가 꺼져 있으면 저장소가 없어도 됩니다(bean 없음).
     */
    @Bean
    fun precheckRawStore(
        properties: PrecheckProperties,
        dataQualityProperties: DataQualityProperties,
        @Qualifier("dataQualityS3Client") s3Client: ObjectProvider<S3Client>,
    ): PrecheckRawStore {
        val storage = dataQualityProperties.storage
        val client = s3Client.ifAvailable
        if (client == null || !dataQualityProperties.enabled || !storage.enabled || storage.type != StorageType.S3) {
            check(!properties.enabled) {
                "footballay.precheck.enabled=true 이면 S3 원문 저장소가 필요합니다 " +
                    "(footballay.data-quality.enabled, storage.enabled=true, storage.type=s3, bucket, region)."
            }
            return DisabledPrecheckRawStore
        }
        return S3PrecheckRawStore(client, storage.bucket)
    }

    private fun requestFactory(http: PrecheckProperties.Http) =
        SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(http.connectTimeout)
            setReadTimeout(http.readTimeout)
        }
}
