package com.footballay.core.infra.precheck.source

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper

/** Spring Boot 기본 ObjectMapper와 같은 역직렬화 동작(알 수 없는 필드 무시, java.time 지원)입니다. */
object PrecheckTestJson {
    val objectMapper: ObjectMapper =
        jacksonObjectMapper()
            .registerModule(JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    fun read(name: String): String =
        requireNotNull(javaClass.getResource("/precheck/$name")) { "test resource not found: $name" }.readText()
}
