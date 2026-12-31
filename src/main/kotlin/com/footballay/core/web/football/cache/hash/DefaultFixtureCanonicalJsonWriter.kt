package com.footballay.core.web.football.cache.hash

import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.stereotype.Component
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.ObjectWriter
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper

/**
 * 해시 입력 안정성을 위해 전용 Jackson writer 설정을 고정합니다.
 *
 * - compact JSON
 * - null 포함
 * - property order 고정
 * - map key order 고정
 */
@Component
class DefaultFixtureCanonicalJsonWriter(
    objectMapper: JsonMapper,
) : FixtureCanonicalJsonWriter {
    @Suppress("DEPRECATION")
    private val canonicalObjectWriter: ObjectWriter =
        objectMapper
            .rebuild()
            .changeDefaultPropertyInclusion { it.withValueInclusion(JsonInclude.Include.ALWAYS) }
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            // Jackson 3은 생성자 프로퍼티를 선언 순서로 먼저 쓰므로 전체를 알파벳순으로 고정합니다.
            .configure(MapperFeature.SORT_CREATOR_PROPERTIES_FIRST, false)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .configure(SerializationFeature.INDENT_OUTPUT, false)
            .build()
            .writer()

    override fun writeAsBytes(response: Any): ByteArray = canonicalObjectWriter.writeValueAsBytes(response)

    override fun writeAsString(response: Any): String = canonicalObjectWriter.writeValueAsString(response)
}
