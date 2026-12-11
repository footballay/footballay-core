package com.footballay.core.infra.match

import com.footballay.core.domain.fixture.FixtureStatusCode
import org.springframework.stereotype.Component
import java.time.Instant

enum class FixtureStatusGroup {
    PENDING,
    LIVE,
    NORMAL_FINISHED,
    NOT_PLAYED,
    UNKNOWN,
}

enum class FixtureSyncPhase {
    PRE_MATCH,
    LIVE,
    POST_MATCH,
    NOT_PLAYED,
}

@Component
class FixtureStatusClassifier {
    fun groupOf(status: FixtureStatusCode?): FixtureStatusGroup =
        when (status) {
            // PST: API-Sports 는 당일 킥오프 지연도 PST 로 내려주고, 새 일정이 정해지면 NS 로 되돌린다.
            // NOT_PLAYED 로 두면 개별 polling 이 끊겨 PST -> 1H 전환을 놓친다 (#66).
            // PENDING 으로 두면 reconciler 의 collection window(kickoff 기준) 안에서만 polling 이 유지된다.
            FixtureStatusCode.TBD,
            FixtureStatusCode.NS,
            FixtureStatusCode.PST,
            -> FixtureStatusGroup.PENDING

            FixtureStatusCode.FIRST_HALF,
            FixtureStatusCode.HT,
            FixtureStatusCode.SECOND_HALF,
            FixtureStatusCode.ET,
            FixtureStatusCode.BT,
            FixtureStatusCode.P,
            FixtureStatusCode.SUSP,
            FixtureStatusCode.INT,
            FixtureStatusCode.LIVE,
            -> FixtureStatusGroup.LIVE

            FixtureStatusCode.FT,
            FixtureStatusCode.AET,
            FixtureStatusCode.PEN,
            -> FixtureStatusGroup.NORMAL_FINISHED

            FixtureStatusCode.CANC,
            FixtureStatusCode.ABD,
            FixtureStatusCode.AWD,
            FixtureStatusCode.WO,
            -> FixtureStatusGroup.NOT_PLAYED

            null -> FixtureStatusGroup.UNKNOWN
        }

    fun determineSyncPhase(
        status: FixtureStatusCode?,
        kickoff: Instant?,
        now: Instant,
    ): FixtureSyncPhase =
        when (groupOf(status)) {
            FixtureStatusGroup.PENDING -> {
                if (status == FixtureStatusCode.NS && kickoff != null && now.isAfter(kickoff)) {
                    FixtureSyncPhase.LIVE
                } else {
                    FixtureSyncPhase.PRE_MATCH
                }
            }
            FixtureStatusGroup.LIVE -> FixtureSyncPhase.LIVE
            FixtureStatusGroup.NORMAL_FINISHED -> FixtureSyncPhase.POST_MATCH
            FixtureStatusGroup.NOT_PLAYED -> FixtureSyncPhase.NOT_PLAYED
            FixtureStatusGroup.UNKNOWN -> FixtureSyncPhase.PRE_MATCH
        }
}
