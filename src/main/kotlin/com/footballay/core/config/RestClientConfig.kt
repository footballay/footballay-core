package com.footballay.core.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper

@Configuration
class RestClientConfig(
    private val objectMapper: JsonMapper,
) {
    @Bean
    fun restClient(): RestClient =
        RestClient
            .builder()
            .messageConverters {
                it.add(JacksonJsonHttpMessageConverter(objectMapper))
            }.build()
}
