package com.footballay.core.infra.precheck.poll

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * raw 응답의 "무엇이 바뀌었나" hash와 gzip 보관입니다.
 * hash는 dedupe용이 아니라 기록용이라, 매 호출 바뀌는 메타 필드만 빼고 계산합니다.
 */
object RawContent {
    private val TOP_LEVEL_VOLATILE = listOf("rate_limit", "subscription", "timezone")
    private val PERIOD_VOLATILE = listOf("minutes", "seconds")

    fun hash(
        objectMapper: ObjectMapper,
        rawJson: String,
    ): String {
        val canonical =
            runCatching {
                val root = objectMapper.readTree(rawJson)
                if (root is ObjectNode) {
                    root.remove(TOP_LEVEL_VOLATILE)
                    root.path("data").path("periods").forEach { period ->
                        (period as? ObjectNode)?.remove(PERIOD_VOLATILE)
                    }
                }
                root.toString()
            }.getOrDefault(rawJson)
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun gzip(rawJson: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(rawJson.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(bytes.inputStream()).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
}
