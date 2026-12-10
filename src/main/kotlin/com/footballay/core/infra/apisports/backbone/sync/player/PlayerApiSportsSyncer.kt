package com.footballay.core.infra.apisports.backbone.sync.player

import com.footballay.core.infra.persistence.apisports.entity.PlayerApiSports
import com.footballay.core.infra.persistence.core.entity.PlayerCore

/**
 * PlayerApiSports 엔티티 동기화를 위한 인터페이스
 *
 * 팀의 선수들을 배치로 처리하여 PlayerApiSports와 PlayerCore 엔티티를 동기화합니다.
 * Team-Player 다대다 관계도 함께 처리합니다.
 */
interface PlayerApiSportsSyncer {
    /**
     * 팀 스쿼드(squad 엔드포인트) 기준으로 선수와 팀 소속을 동기화합니다.
     *
     * squad 응답은 팀 전체 명단이고 선수 기본 정보도 완전합니다. 그래서:
     * - 팀 소속: [com.footballay.core.infra.core.TeamMembershipSyncMode.REPLACE] (명단에 없는 기존 소속 선수 제거)
     * - 기존 선수 정보: DTO 값으로 덮어씀 (preventUpdate=true 선수 제외)
     *
     * @param teamApiId 팀의 API ID
     * @param dtos 팀 스쿼드 전체 선수 DTO 목록
     * @return 처리된 PlayerApiSports 엔티티 목록
     */
    fun syncPlayersOfTeamBySquad(
        teamApiId: Long,
        dtos: List<PlayerApiSportsCreateDto>,
    ): List<PlayerApiSports>

    /**
     * 경기 출전 명단 기준으로 선수와 팀 소속을 동기화합니다.
     *
     * 경기 명단은 "이 경기에 이 팀으로 나왔다"는 부분 증거이고, 선수 정보도 apiId·name·그 경기 포지션뿐입니다. 그래서:
     * - 팀 소속: [com.footballay.core.infra.core.TeamMembershipSyncMode.ADD_ONLY] (추가만, 명단에 없는 기존 소속은 유지)
     * - 기존 선수 정보: 생성 전용. 비어 있는(null 또는 공백) name·position만 채움 (preventUpdate=true 선수 제외)
     *
     * @param teamApiId 팀의 API ID
     * @param dtos 해당 경기에 이 팀으로 출전한 선수 DTO 목록
     * @return 처리된 PlayerApiSports 엔티티 목록
     */
    fun syncPlayersOfTeamByLineup(
        teamApiId: Long,
        dtos: List<PlayerApiSportsCreateDto>,
    ): List<PlayerApiSports>

    /**
     * 팀 연관관계 없이 선수들을 동기화합니다.
     *
     * @param dtos 동기화할 선수 DTO 목록
     * @return 처리된 PlayerCore 엔티티 목록
     */
    fun syncPlayerWithoutTeam(dtos: List<PlayerApiSportsCreateDto>): List<PlayerCore>
}
