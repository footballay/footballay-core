package com.footballay.core.infra.precheck.source

import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

/** Spring Boot 기본 ObjectMapper와 같은 역직렬화 동작(알 수 없는 필드 무시, java.time 지원)입니다. */
object PrecheckTestJson {
    val objectMapper: ObjectMapper =
        JsonMapper
            .builderWithJackson2Defaults()
            .addModule(kotlinModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()

    fun read(name: String): String =
        requireNotNull(javaClass.getResource("/precheck/$name")) { "test resource not found: $name" }.readText()
}
