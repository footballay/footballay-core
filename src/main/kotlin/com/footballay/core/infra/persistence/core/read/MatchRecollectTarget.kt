package com.footballay.core.infra.persistence.core.read

/** 재수집 대상 경기. available 경기는 재수집 뒤 사용자 캐시도 새로 고칩니다. */
data class MatchRecollectTarget(
    val uid: String,
    val available: Boolean,
)
