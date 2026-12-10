package com.footballay.core.infra.apisports.match.persist.player.planner

import com.footballay.core.infra.apisports.match.plan.dto.MatchPlayerDto
import com.footballay.core.infra.persistence.apisports.entity.live.ApiSportsMatchPlayer

/**
 * MatchPlayer 변경 작업 명세서
 *
 * 데이터베이스에 적용할 구체적인 변경 작업들을 담는 컨테이너입니다.
 *
 * **구성 요소:**
 * - **toCreate**: 새로 생성할 엔티티와 그 엔티티를 만든 DTO
 * - **toRetain**: DTO와 매칭되어 유지될 엔티티와 매칭된 DTO (변경 여부와 무관)
 * - **toDelete**: 삭제할 엔티티들
 *
 * toCreate, toRetain은 planner가 키로 정한 DTO-엔티티 짝을 그대로 담습니다.
 * 이후 단계(PlayerApiSports 연결, 라인업 정보 적용)는 이 짝을 사용해야 하며, 이름으로 DTO를 다시 찾으면 안 됩니다.
 * 동명이인이 있으면 다른 선수의 DTO가 걸리기 때문입니다.
 */
data class MatchPlayerChangeSet(
    val toCreate: List<PlannedMatchPlayer>,
    val toRetain: List<PlannedMatchPlayer>,
    val toDelete: List<ApiSportsMatchPlayer>,
    // 변경 없는 것들
    val toSame: List<ApiSportsMatchPlayer> = emptyList(),
) {
    // 편의 메서드들
    val totalCount: Int get() = toCreate.size + toRetain.size + toDelete.size + toSame.size
    val createCount: Int get() = toCreate.size
    val retainedCount: Int get() = toRetain.size
    val deleteCount: Int get() = toDelete.size

    /**
     * 변경 작업이 있는지 확인
     */
    fun hasRetained(): Boolean = totalCount > 0

    companion object {
        /**
         * 빈 변경 작업 명세서 생성
         */
        fun empty(): MatchPlayerChangeSet =
            MatchPlayerChangeSet(
                toCreate = emptyList(),
                toRetain = emptyList(),
                toDelete = emptyList(),
            )
    }
}

/**
 * planner가 매칭한 DTO와 엔티티의 짝
 *
 * [ApiSportsMatchPlayer]에는 ApiSports 선수 id를 담는 필드가 없고, [ApiSportsMatchPlayer.playerApiSports]를 거쳐야만 알 수 있습니다.
 * 새로 만든 엔티티는 아직 연결 전이므로, 어느 선수인지는 이 짝의 [dto]로만 알 수 있습니다.
 */
data class PlannedMatchPlayer(
    val dto: MatchPlayerDto,
    val entity: ApiSportsMatchPlayer,
)
