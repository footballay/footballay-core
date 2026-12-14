package com.footballay.core.infra.precheck.model

enum class PrecheckTargetStatus {
    SCHEDULED,
    PRE,
    LIVE,
    POST,
    DONE,
    NOT_PLAYED,
    CANCELLED,
    BUDGET_EXHAUSTED,
}
