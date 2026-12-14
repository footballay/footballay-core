package com.footballay.core.infra.precheck.model

/** pre-check 내부 전용 provider 구분. DQ 공유 계약인 FootballDataProvider와 섞지 않는다. */
enum class PrecheckProvider {
    SPORTMONKS,
    API_SPORTS,
}
