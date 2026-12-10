package com.footballay.core.infra.apisports.shared

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class ApiSportsPlayerPositionPolicyTest {
    @ParameterizedTest
    @CsvSource(
        "Goalkeeper, G",
        "Defender, D",
        "Midfielder, M",
        "Attacker, F",
        "attacker, F",
        "ATTACKER, F",
        "G, G",
        "D, D",
        "M, M",
        "F, F",
        "f, F",
    )
    fun `알려진 값은 한 글자 대문자로 바뀐다`(
        input: String,
        expected: String,
    ) {
        assertEquals(expected, ApiSportsPlayerPositionPolicy.normalize(input))
    }

    @Test
    fun `앞뒤 공백은 무시한다`() {
        assertEquals("F", ApiSportsPlayerPositionPolicy.normalize("  Attacker \t"))
        assertEquals("M", ApiSportsPlayerPositionPolicy.normalize(" m "))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " ", "\t"])
    fun `빈 값과 공백은 null이 된다`(input: String) {
        assertNull(ApiSportsPlayerPositionPolicy.normalize(input))
    }

    @Test
    fun `null은 null이 된다`() {
        assertNull(ApiSportsPlayerPositionPolicy.normalize(null))
    }

    @ParameterizedTest
    @ValueSource(strings = ["Winger", "Forward", "FW", " Striker "])
    fun `모르는 값은 원본 그대로 반환한다`(input: String) {
        assertEquals(input, ApiSportsPlayerPositionPolicy.normalize(input))
    }
}
