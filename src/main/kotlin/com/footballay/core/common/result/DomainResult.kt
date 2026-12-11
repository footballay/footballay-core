package com.footballay.core.common.result

/**
 * 퍼사드/도메인 유즈케이스의 표준 결과 타입.
 *
 * 이 클래스는 경계 간에서 리턴 값을 감싸는 데 사용합니다.
 * DomainResult 를 리턴 타입으로 사용했다면 해당 함수의 반환 값은 항상 외부로 전달되어도
 * 상관없는 성공 페이로드 또는 실패 정보를 담고 있어야 합니다.
 * 내부 helper 간 제어 흐름을 표현하기 위한 타입으로는 사용하지 않는 것을 권장합니다.
 *
 * S: 성공 페이로드(대부분 Int/Unit, 필요 시 도메인 전용 DTO)
 * F: 실패 타입(초기에는 DomainFail.Validation, DomainFail.NotFound만 사용)
 */
sealed class DomainResult<out S : Any, out F : DomainFail> {
    data class Success<out S : Any>(
        val value: S,
    ) : DomainResult<S, Nothing>()

    data class Fail<out F : DomainFail>(
        val error: F,
    ) : DomainResult<Nothing, F>()

    fun getOrNull(): S? =
        when (this) {
            is Success -> this.value
            is Fail -> null
        }

    fun errorOrNull(): F? =
        when (this) {
            is Success -> null
            is Fail -> this.error
        }
}

/**
 * 성공시 Transform 적용, 실패시 기존 Fail 유지
 *
 * 성능 검증되지 않음
 */
inline fun <S : Any, F : DomainFail, R : Any> DomainResult<S, F>.map(transform: (S) -> R): DomainResult<R, F> =
    when (this) {
        is DomainResult.Success -> DomainResult.Success(transform(this.value))
        is DomainResult.Fail -> DomainResult.Fail(this.error)
    }
