package com.footballay.core.infra.core

import com.footballay.core.infra.apisports.backbone.sync.player.PlayerApiSportsCreateDto
import com.footballay.core.infra.persistence.core.entity.PlayerCore

/**
 * PlayerCore 엔티티 동기화를 위한 서비스 인터페이스
 *
 * PlayerCore 엔티티의 생성, 업데이트, 배치 처리를 담당합니다.
 */
interface PlayerCoreSyncService {
    /**
     * 단일 PlayerCore를 생성합니다.
     *
     * @param dto PlayerCore 생성에 필요한 DTO
     * @return 생성된 PlayerCore 엔티티
     */
    fun savePlayerCore(dto: PlayerApiSportsCreateDto): PlayerCore

    /**
     * ApiSports DTO로부터 PlayerCore를 생성합니다.
     *
     * @param dto ApiSports DTO
     * @return 생성된 PlayerCore 엔티티
     */
    fun savePlayerCoreFromApiSports(dto: PlayerApiSportsCreateDto): PlayerCore

    /**
     * ApiSports DTO 목록으로부터 PlayerCore들을 배치로 생성합니다.
     *
     * @param dtos ApiSports DTO와 apiId의 쌍 목록
     * @return 생성된 PlayerCore 맵 (apiId -> PlayerCore)
     */
    fun createPlayerCoresFromApiSports(dtos: List<Pair<Long, PlayerApiSportsCreateDto>>): Map<Long, PlayerCore>

    /**
     * PlayerCore를 업데이트합니다.
     *
     * @param playerCore 업데이트할 PlayerCore 엔티티
     * @param dto 업데이트에 사용할 DTO
     * @return 업데이트된 PlayerCore 엔티티
     */
    fun updatePlayerCore(
        playerCore: PlayerCore,
        dto: PlayerApiSportsCreateDto,
    ): PlayerCore

    /**
     * PlayerCore들을 배치로 업데이트합니다.
     *
     * @param playerCoreDtos PlayerCore와 DTO의 쌍 목록
     * @return 업데이트된 PlayerCore 엔티티 목록
     */
    fun updatePlayerCores(playerCoreDtos: List<Pair<PlayerCore, PlayerApiSportsCreateDto>>): List<PlayerCore>

    /**
     * 비어 있는(null 또는 공백) name·position만 채웁니다. 값이 있는 필드는 건드리지 않습니다.
     *
     * Core를 채울 수 있는 것은 primary provider뿐입니다. 현재 primary 판별 로직은 없고
     * ApiSports를 primary로 간주합니다 ([TeamPlayerCoreSyncService]의 "Provider 위계" 규약 참고).
     * non-primary provider가 도입되면 그 provider는 이 메서드를 호출하지 않아야 합니다.
     *
     * @param playerCore 영속 상태의 PlayerCore
     * @param name 채울 이름 후보
     * @param position 채울 포지션 후보
     */
    fun fillBlankNameAndPosition(
        playerCore: PlayerCore,
        name: String?,
        position: String?,
    )
}
