package com.footballay.core.infra.dataquality.raw

import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import java.security.MessageDigest
import java.util.Base64

interface RawResponseCanonicalHasher {
    fun hash(rawJson: String): String
}

@Component
class DefaultRawResponseCanonicalHasher(
    objectMapper: JsonMapper,
) : RawResponseCanonicalHasher {
    private val objectMapper: JsonMapper =
        objectMapper
            .rebuild()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .configure(SerializationFeature.INDENT_OUTPUT, false)
            .build()

    override fun hash(rawJson: String): String {
        val canonicalBytes = canonicalizeAsBytes(rawJson)
        val digest = MessageDigest.getInstance(SHA_256).digest(canonicalBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun canonicalizeAsBytes(rawJson: String): ByteArray {
        val root =
            try {
                objectMapper.readTree(rawJson)
            } catch (ex: JacksonException) {
                throw IllegalArgumentException("Raw response body is not valid JSON", ex)
            }

        return objectMapper.writeValueAsBytes(canonicalize(root))
    }

    private fun canonicalize(node: JsonNode): JsonNode =
        when {
            node.isObject -> canonicalizeObject(node as ObjectNode)
            node.isArray -> canonicalizeArray(node as ArrayNode)
            else -> node.deepCopy()
        }

    private fun canonicalizeObject(node: ObjectNode): ObjectNode {
        val canonical = objectMapper.createObjectNode()
        node
            .properties()
            .sortedBy { it.key }
            .forEach { (fieldName, value) ->
                canonical.set(fieldName, canonicalize(value))
            }
        return canonical
    }

    private fun canonicalizeArray(node: ArrayNode): ArrayNode {
        val canonical = objectMapper.createArrayNode()
        node.forEach { item ->
            canonical.add(canonicalize(item))
        }
        return canonical
    }

    private companion object {
        const val SHA_256 = "SHA-256"
    }
}
