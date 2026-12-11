package com.footballay.core.infra.apisports.shared

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("ApiSportsPlayerIdNormalizer 테스트")
class ApiSportsPlayerIdNormalizerTest {
    @Test
    @DisplayName("null은 id 없음(null)으로 유지합니다")
    fun nullStaysNull() {
        assertThat(ApiSportsPlayerIdNormalizer.normalize(null)).isNull()
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L, Long.MIN_VALUE])
    @DisplayName("0 이하의 id는 id 없음(null)으로 바꿉니다")
    fun nonPositiveBecomesNull(rawId: Long) {
        assertThat(ApiSportsPlayerIdNormalizer.normalize(rawId)).isNull()
    }

    @ParameterizedTest
    @ValueSource(longs = [1L, 1759L, 410229L])
    @DisplayName("양수 id는 그대로 둡니다")
    fun positiveIsKept(rawId: Long) {
        assertThat(ApiSportsPlayerIdNormalizer.normalize(rawId)).isEqualTo(rawId)
    }
}
