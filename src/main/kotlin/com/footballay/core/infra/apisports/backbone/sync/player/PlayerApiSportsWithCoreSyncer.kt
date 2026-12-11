package com.footballay.core.infra.apisports.backbone.sync.player

import com.footballay.core.infra.apisports.shared.ApiSportsPlayerPositionPolicy
import com.footballay.core.infra.core.PlayerCoreSyncService
import com.footballay.core.infra.core.TeamMembershipSyncMode
import com.footballay.core.infra.core.TeamPlayerCoreSyncService
import com.footballay.core.infra.persistence.apisports.entity.PlayerApiSports
import com.footballay.core.infra.persistence.apisports.repository.PlayerApiSportsRepository
import com.footballay.core.infra.persistence.apisports.repository.TeamApiSportsRepository
import com.footballay.core.infra.persistence.core.entity.PlayerCore
import com.footballay.core.logger
import jakarta.transaction.Transactional
import org.springframework.stereotype.Component
import org.springframework.util.StringUtils

/**
 * ApiSports 선수 데이터를 Core 시스템과 동기화하는 핵심 구현체
 *
 * ## 주요 책임
 * - ApiSports API에서 받은 선수 데이터를 Core 시스템과 연동
 * - PlayerApiSports 엔티티와 PlayerCore 엔티티 간의 연관관계 관리
 * - 팀별 선수 목록 동기화 및 연관관계 업데이트
 * - Core가 없는 선수 데이터에 대한 자동 Core 생성
 *
 * ## 주요 진입 메서드
 * - `syncPlayersOfTeamBySquad()`: 팀 스쿼드 기준 동기화 (명단에 없는 소속 선수 제거)
 * - `syncPlayersOfTeamByLineup()`: 경기 출전 명단 기준 동기화 (소속 선수 추가만, 제거 안 함)
 * - `syncPlayerWithoutTeam()`: 팀 없이 선수만 동기화 (Core 생성만)
 *
 * ## 핵심 동작 패턴
 * 1. **기존 데이터 분석**: PlayerApiSports와 PlayerCore 존재 여부에 따른 케이스 분리
 * 2. **Core 자동 생성**: Core가 없는 ApiSports 데이터에 대해 PlayerCore 자동 생성
 * 3. **연관관계 관리**: TeamCore와 PlayerCore 간의 연관관계 동기화
 * 4. **배치 처리**: 성능 최적화를 위한 배치 저장 및 연관관계 처리
 * 5. **데이터 무결성**: preventUpdate 플래그를 통한 선택적 업데이트 제어
 *
 * ## 처리 케이스
 * - **Case 1**: PlayerApiSports + PlayerCore 모두 존재 → 진입점에 따라 갱신
 *   (스쿼드: 덮어쓰기 / 경기 명단: 비어 있는 name·position만 채움, preventUpdate=true면 건너뜀)
 * - **Case 2**: PlayerApiSports만 존재, PlayerCore 없음 → Core 생성 후 연결
 * - **Case 3**: 둘 다 없음 → 새로 생성
 *
 * @author Footballay Core Team
 * @since 1.0.0
 */
@Component
class PlayerApiSportsWithCoreSyncer(
    // Api sports repos
    private val teamApiSportsRepository: TeamApiSportsRepository,
    private val playerApiRepository: PlayerApiSportsRepository,
    // Core services
    private val playerCoreSyncService: PlayerCoreSyncService,
    private val teamPlayerCoreSyncService: TeamPlayerCoreSyncService,
) : PlayerApiSportsSyncer {
    private val log = logger()

    private fun formatApiSportsPlayerPhoto(apiId: Long) = "https://media.api-sports.io/football/players/$apiId.png"

    @Transactional
    override fun syncPlayersOfTeamBySquad(
        teamApiId: Long,
        dtos: List<PlayerApiSportsCreateDto>,
    ): List<PlayerApiSports> =
        syncPlayersOfTeam(teamApiId, dtos, TeamMembershipSyncMode.REPLACE, overwriteExistingInfo = true)

    @Transactional
    override fun syncPlayersOfTeamByLineup(
        teamApiId: Long,
        dtos: List<PlayerApiSportsCreateDto>,
    ): List<PlayerApiSports> =
        syncPlayersOfTeam(teamApiId, dtos, TeamMembershipSyncMode.ADD_ONLY, overwriteExistingInfo = false)

    /**
     * 두 진입점의 공통 핵심 로직.
     *
     * 명단을 얼마나 믿을지는 진입점이 정해서 넘깁니다. 이 함수는 받은 대로 따릅니다.
     * - [membershipMode]: 팀 소속 갱신 방식 (core에 그대로 전달)
     * - [overwriteExistingInfo]: true면 기존 선수 정보를 덮어쓰고, false면 비어 있는 name·position만 채웁니다.
     *
     * ## 팀 소속은 한 지점에서만 결정한다
     * 팀 소속(team_player_core)의 추가·삭제는 마지막 [TeamPlayerCoreSyncService.updateTeamPlayerRelationships]
     * 호출 한 번으로만 일어납니다. 중간 단계(케이스 분리, PlayerCore 생성, PlayerApiSports 갱신·저장)는
     * 팀 소속을 읽지도 쓰지도 않습니다. 근거:
     * - 중간 단계는 team_player_core 리포지토리나 `TeamCore.teamPlayers`에 접근하지 않습니다.
     * - PlayerApiSports.playerCore, TeamApiSports.teamCore에는 cascade가 없고,
     *   PlayerCore에는 팀 소속 컬렉션이 없어 저장이 팀 소속으로 전파되지 않습니다.
     *
     * 과거에는 신규 PlayerCore의 소속을 중간에서 먼저 만들고 마지막에 다시 비교했지만,
     * 결과가 같아 마지막 한 번으로 모았습니다. 중간 단계에 팀 소속 변경을 추가하지 마세요.
     */
    private fun syncPlayersOfTeam(
        teamApiId: Long,
        rawDtos: List<PlayerApiSportsCreateDto>,
        membershipMode: TeamMembershipSyncMode,
        overwriteExistingInfo: Boolean,
    ): List<PlayerApiSports> {
        val dtos = normalizePositions(rawDtos)
        val teamApiSports =
            teamApiSportsRepository.findTeamApiSportsByApiIdWithTeamCore(teamApiId)
                ?: throw IllegalArgumentException("Team not found with apiId=$teamApiId")

        val teamCore =
            teamApiSports.teamCore
                ?: throw IllegalArgumentException("TeamCore not found for team apiId=$teamApiId")

        // 모든 DTO의 apiId 목록
        val playerApiIds = dtos.mapNotNull { it.apiId }
        log.info(
            "Processing players for teamApiId: {}, membershipMode: {}, overwriteExistingInfo: {}, playerApiIds: {}",
            teamApiId,
            membershipMode,
            overwriteExistingInfo,
            playerApiIds,
        )

        // 기존 PlayerApiSports 엔티티 조회
        val existingPlayerApiSportsMap = findAndMapExistingPlayerApiSports(playerApiIds)
        log.info("Existing PlayerApiSports found: {}", existingPlayerApiSportsMap.keys)

        // PlayerApiSports 엔티티 처리 (기존 업데이트 또는 새로 생성)
        val processedPlayerApiSportsList =
            processPlayerApiSportsEntitiesBatch(dtos, existingPlayerApiSportsMap, overwriteExistingInfo)
        log.info("Processed PlayerApiSports entities: {}", processedPlayerApiSportsList.map { it.apiId })

        // TeamCore와 PlayerCore 간의 연관관계 업데이트 (추가/제거 판단은 여기 한 곳에서만)
        val processedPlayerCores = processedPlayerApiSportsList.mapNotNull { it.playerCore }
        teamPlayerCoreSyncService.updateTeamPlayerRelationships(teamCore, processedPlayerCores, membershipMode)
        log.info("Updated TeamCore with new PlayerCores for teamApiId: {}", teamApiId)

        return processedPlayerApiSportsList
    }

    @Transactional
    override fun syncPlayerWithoutTeam(dtos: List<PlayerApiSportsCreateDto>): List<PlayerCore> =
        syncPlayersWithoutTeam(normalizePositions(dtos))

    private fun syncPlayersWithoutTeam(dtos: List<PlayerApiSportsCreateDto>): List<PlayerCore> {
        if (dtos.isEmpty()) {
            log.warn("At least one player must be provided")
            return emptyList()
        }

        val playerApiIds = dtos.mapNotNull { it.apiId }
        val existingPlayerApiSportsMap = findAndMapExistingPlayerApiSports(playerApiIds)

        log.info("syncPlayerWithoutTeam - Processing players: {}", playerApiIds)
        log.info("syncPlayerWithoutTeam - Existing PlayerApiSports found: {}", existingPlayerApiSportsMap.keys)

        // PlayerCore 들을 메모리에서 직접 수집 (N+1 방지)
        val collectedPlayerCores = mutableListOf<PlayerCore>()
        val processedPlayers =
            processPlayerApiSportsEntitiesWithCoreCollection(
                dtos,
                existingPlayerApiSportsMap,
                collectedPlayerCores,
            )

        log.info(
            "syncPlayerWithoutTeam - Returning {} PlayerCore entities from memory collection",
            collectedPlayerCores.size,
        )
        return collectedPlayerCores
    }

    /**
     * 모든 진입점에서 position을 저장 형태(G/D/M/F)로 맞춥니다.
     * 이후 PlayerApiSports와 PlayerCore 생성·갱신은 정규화된 값만 사용합니다.
     */
    private fun normalizePositions(dtos: List<PlayerApiSportsCreateDto>): List<PlayerApiSportsCreateDto> =
        dtos.map {
            it.copy(position = ApiSportsPlayerPositionPolicy.normalize(it.position))
        }

    /**
     * 기존 PlayerApiSports 엔티티들을 조회하고 apiId로 매핑하여 반환
     */
    private fun findAndMapExistingPlayerApiSports(playerApiIds: List<Long>): Map<Long, PlayerApiSports> {
        val existingPlayerApiSports = playerApiRepository.findAllByApiIdIn(playerApiIds)
        return existingPlayerApiSports.associateBy { it.apiId ?: -1L }
    }

    /**
     * PlayerApiSports 엔티티들을 배치로 처리하여 저장합니다.
     *
     * ### 처리 과정
     * - STEP 1: 케이스 분리 - 기존 데이터와 새로운 DTO를 비교하여 3가지 케이스로 분류
     * - STEP 2: PlayerCore 배치 생성 - Core가 필요한 케이스들에 대해 PlayerCore를 배치로 생성
     * - STEP 3: PlayerApiSports 엔티티 준비 - 모든 PlayerApiSports 엔티티를 준비 (기존 업데이트 + 새로 생성)
     * - STEP 4: 기존 선수 기본 정보 갱신 (진입점이 정한 정책: 덮어쓰기 또는 빈칸 채우기)
     * - STEP 5: 최종 배치 저장 - 모든 PlayerApiSports 엔티티를 한 번에 저장
     *
     * 팀 소속(team_player_core)은 여기서 만들지 않습니다. 호출자가
     * [TeamPlayerCoreSyncService.updateTeamPlayerRelationships]로 한 번에 갱신합니다.
     *
     * @param playerDtos 처리할 선수 DTO 목록
     * @param existingPlayerApiSportsMap 기존 PlayerApiSports 엔티티 맵 (apiId -> PlayerApiSports)
     * @param overwriteExistingInfo 기존 선수 정보를 덮어쓸지 여부
     * @return 처리된 PlayerApiSports 엔티티 목록
     */
    private fun processPlayerApiSportsEntitiesBatch(
        playerDtos: List<PlayerApiSportsCreateDto>,
        existingPlayerApiSportsMap: Map<Long, PlayerApiSports>,
        overwriteExistingInfo: Boolean,
    ): List<PlayerApiSports> {
        // STEP 1: 케이스 분리
        val cases = separateCases(playerDtos, existingPlayerApiSportsMap)

        // STEP 2: PlayerCore 배치 생성
        val playerCoreMap = createPlayerCoresBatch(cases)

        // STEP 3: PlayerApiSports 엔티티 준비
        val allPlayerApiSports = prepareAllPlayerApiSports(cases, playerCoreMap)

        // STEP 4: 기존 선수 기본 정보 갱신
        updateExistingPlayerApiSports(allPlayerApiSports, playerDtos, overwriteExistingInfo)

        // STEP 5: 최종 배치 저장
        return saveAllPlayerApiSports(allPlayerApiSports)
    }

    /**
     * STEP 1: 케이스 분리
     *
     * 입력된 선수 DTO들과 기존 PlayerApiSports 엔티티들을 비교하여 3가지 케이스로 분류합니다:
     * 1. bothExistPlayers: PlayerApiSports와 PlayerCore가 모두 존재하는 경우 (업데이트 대상)
     * 2. apiOnlyPlayers: PlayerApiSports는 존재하지만 PlayerCore가 없는 경우 (Core 연결 대상)
     * 3. bothNewDtos: PlayerApiSports와 PlayerCore가 모두 없는 경우 (새로 생성 대상)
     *
     * @param playerDtos 처리할 선수 DTO 목록
     * @param existingPlayerApiSportsMap 기존 PlayerApiSports 엔티티 맵
     * @return 분류된 케이스들
     */
    private fun separateCases(
        playerDtos: List<PlayerApiSportsCreateDto>,
        existingPlayerApiSportsMap: Map<Long, PlayerApiSports>,
    ): PlayerProcessingCases {
        val bothExistPlayers = mutableListOf<PlayerApiSports>()
        val apiOnlyPlayers = mutableListOf<Pair<PlayerApiSports, PlayerApiSportsCreateDto>>()
        val bothNewDtos = mutableListOf<PlayerApiSportsCreateDto>()

        playerDtos.forEach { dto ->
            val existingPlayer = existingPlayerApiSportsMap[dto.apiId]
            if (existingPlayer != null) {
                if (existingPlayer.playerCore != null) {
                    // CASE 1: 둘다 존재 (PlayerApiSports + PlayerCore) - 업데이트 대상
                    bothExistPlayers.add(existingPlayer)
                } else {
                    // CASE 2: API만 존재 (PlayerApiSports만 있고 PlayerCore 없음) - Core 연결 대상
                    apiOnlyPlayers.add(existingPlayer to dto)
                }
            } else {
                // CASE 3: 둘다 없음 (PlayerApiSports + PlayerCore 모두 없음) - 새로 생성 대상
                bothNewDtos.add(dto)
            }
        }

        return PlayerProcessingCases(bothExistPlayers, apiOnlyPlayers, bothNewDtos)
    }

    /**
     * STEP 2: PlayerCore 배치 생성
     *
     * Core가 필요한 케이스들(apiOnlyPlayers, bothNewDtos)에 대해 PlayerCore를 배치로 생성합니다.
     * 성능 최적화를 위해 개별 저장이 아닌 배치 저장을 사용합니다.
     *
     * @param cases 분류된 케이스들
     * @return 생성된 PlayerCore 맵 (apiId -> PlayerCore)
     */
    private fun createPlayerCoresBatch(cases: PlayerProcessingCases): Map<Long, PlayerCore> {
        val playerCoreCreatePairs = mutableListOf<Pair<Long, PlayerApiSportsCreateDto>>()

        // 새로 생성할 PlayerCore들 (bothNewDtos)
        playerCoreCreatePairs.addAll(cases.bothNewDtos.filter { it.apiId != null }.map { it.apiId!! to it })

        // Core 연결이 필요한 PlayerCore들 (apiOnlyPlayers)
        playerCoreCreatePairs.addAll(
            cases.apiOnlyPlayers.map { it.first.apiId to it.second }.filter { it.first != null }.map {
                it.first!! to
                    it.second
            },
        )

        return if (playerCoreCreatePairs.isNotEmpty()) {
            playerCoreSyncService.createPlayerCoresFromApiSports(playerCoreCreatePairs)
        } else {
            emptyMap()
        }
    }

    /**
     * STEP 3: PlayerApiSports 엔티티 준비
     *
     * 모든 PlayerApiSports 엔티티를 준비합니다:
     * - 기존 엔티티들 (bothExistPlayers, apiOnlyPlayers)
     * - 새로 생성할 엔티티들 (bothNewDtos)
     *
     * @param cases 분류된 케이스들
     * @param playerCoreMap 생성된 PlayerCore 맵
     * @return 모든 PlayerApiSports 엔티티 맵 (apiId -> PlayerApiSports)
     */
    private fun prepareAllPlayerApiSports(
        cases: PlayerProcessingCases,
        playerCoreMap: Map<Long, PlayerCore>,
    ): Map<Long, PlayerApiSports> {
        val allPlayerApiSports = mutableMapOf<Long, PlayerApiSports>()

        // 기존 엔티티들 추가
        cases.bothExistPlayers.forEach { player ->
            player.apiId?.let { allPlayerApiSports[it] = player }
        }

        // Core 연결이 필요한 엔티티들 처리.
        // Provider 엔티티는 Core가 있어야 존재할 수 있다는 핵심 가정에 따라, preventUpdate와 무관하게 Core를 연결한다.
        cases.apiOnlyPlayers.forEach { (playerApiSports, dto) ->
            val playerCore = playerCoreMap[playerApiSports.apiId]
            if (playerCore != null) {
                playerApiSports.playerCore = playerCore
            }
            playerApiSports.apiId?.let { allPlayerApiSports[it] = playerApiSports }
        }

        // 새로 생성할 엔티티들 생성 (비영속 상태)
        cases.bothNewDtos.forEach { dto ->
            val playerCore = playerCoreMap[dto.apiId]
            if (playerCore != null && dto.apiId != null) {
                val newPlayerApiSports =
                    createApiSportsPlayerEntity(playerCore, dto)
                allPlayerApiSports[dto.apiId] = newPlayerApiSports
            }
        }

        return allPlayerApiSports
    }

    /**
     * STEP 4: 기존 선수 기본 정보 갱신
     *
     * 진입점이 정한 [overwriteExistingInfo]에 따라 갱신합니다.
     * - true (스쿼드): PlayerApiSports 기본 정보를 DTO 값으로 덮어씁니다. PlayerCore는 건드리지 않습니다.
     * - false (경기 명단): 생성 전용. PlayerApiSports와 PlayerCore의 name·position이 비어 있을 때만 채웁니다.
     *
     * preventUpdate=true 선수는 수동 관리 대상이므로 어떤 갱신도 하지 않습니다.
     * 이번 호출에서 새로 만든 엔티티도 이 맵에 있지만, DTO 값으로 만들었으므로 결과가 같습니다.
     *
     * @param allPlayerApiSports 모든 PlayerApiSports 엔티티 맵
     * @param playerDtos 원본 선수 DTO 목록
     * @param overwriteExistingInfo 기존 선수 정보를 덮어쓸지 여부
     */
    private fun updateExistingPlayerApiSports(
        allPlayerApiSports: Map<Long, PlayerApiSports>,
        playerDtos: List<PlayerApiSportsCreateDto>,
        overwriteExistingInfo: Boolean,
    ) {
        val playerDtosMap = playerDtos.associateBy { it.apiId }

        allPlayerApiSports.values.forEach { playerApiSports ->
            val dto = playerDtosMap[playerApiSports.apiId]
            if (dto == null || playerApiSports.preventUpdate) return@forEach

            if (overwriteExistingInfo) {
                updatePlayerApiSports(playerApiSports, dto)
            } else {
                fillBlankNameAndPosition(playerApiSports, dto)
            }
        }
    }

    /**
     * 덮어쓰지 않는 진입점의 기존 선수 처리: 비어 있는 name·position만 채웁니다.
     */
    private fun fillBlankNameAndPosition(
        playerApiSports: PlayerApiSports,
        dto: PlayerApiSportsCreateDto,
    ) {
        if (playerApiSports.name.isNullOrBlank() && !dto.name.isNullOrBlank()) {
            playerApiSports.name = dto.name
        }
        if (playerApiSports.position.isNullOrBlank() && !dto.position.isNullOrBlank()) {
            playerApiSports.position = dto.position
        }

        // Core 빈칸 채우기는 primary provider만 할 수 있다. 현재 ApiSports를 primary로 간주한다.
        // primary 판별이 도입되면 non-primary일 때 이 호출을 하지 않아야 한다 (TeamPlayerCoreSyncService KDoc의 "Provider 위계" 참고).
        playerApiSports.playerCore?.let {
            playerCoreSyncService.fillBlankNameAndPosition(it, dto.name, dto.position)
        }
    }

    /**
     * STEP 5: 최종 배치 저장
     *
     * 모든 PlayerApiSports 엔티티를 한 번에 배치로 저장합니다.
     *
     * @param allPlayerApiSports 모든 PlayerApiSports 엔티티 맵
     * @return 저장된 PlayerApiSports 엔티티 목록
     */
    private fun saveAllPlayerApiSports(allPlayerApiSports: Map<Long, PlayerApiSports>): List<PlayerApiSports> =
        playerApiRepository.saveAll(allPlayerApiSports.values)

    /**
     * PlayerApiSports 엔티티 처리와 동시에 PlayerCore를 수집합니다. (N+1 방지용)
     *
     * 팀과 무관한 경로입니다. 팀 소속(team_player_core)은 만들지도 바꾸지도 않습니다.
     *
     * @param playerDtos 처리할 선수 DTO 목록
     * @param existingPlayerApiSportsMap 기존 PlayerApiSports 엔티티 맵
     * @param playerCoreCollector PlayerCore 수집기
     * @return 처리된 PlayerApiSports 엔티티 목록
     */
    private fun processPlayerApiSportsEntitiesWithCoreCollection(
        playerDtos: List<PlayerApiSportsCreateDto>,
        existingPlayerApiSportsMap: Map<Long, PlayerApiSports>,
        playerCoreCollector: MutableList<PlayerCore>,
    ): List<PlayerApiSports> {
        if (existingPlayerApiSportsMap.isEmpty()) {
            log.warn("if existingPlayerApiSportsMap is empty, all players will be created as new")
        }

        val result = mutableListOf<PlayerApiSports>()

        playerDtos.forEach { dto ->
            val existingPlayerApiSports = existingPlayerApiSportsMap[dto.apiId]

            if (existingPlayerApiSports != null) {
                // 케이스 1: 기존 PlayerApiSports 업데이트
                val updatedPlayerApiSports = updateExistingPlayerApiSports(existingPlayerApiSports, dto)
                result.add(updatedPlayerApiSports)

                // PlayerCore 수집 (이미 메모리에 있음)
                updatedPlayerApiSports.playerCore?.let { playerCoreCollector.add(it) }
            } else {
                // 케이스 2: 새로운 PlayerApiSports 생성
                val newPlayerApiSports = createNewPlayerApiSports(dto)
                result.add(newPlayerApiSports)

                // PlayerCore 수집 (방금 생성된 것, 메모리에 있음)
                newPlayerApiSports.playerCore?.let { playerCoreCollector.add(it) }
            }
        }

        val savedEntities = playerApiRepository.saveAll(result)
        log.info(
            "Saved {} PlayerApiSports entities, collected {} PlayerCore entities",
            savedEntities.size,
            playerCoreCollector.size,
        )

        return savedEntities
    }

    /**
     * 기존 PlayerApiSports 엔티티 업데이트
     *
     * preventUpdate=true인 선수는 수동 관리 대상이므로 기본 정보를 갱신하지 않고 warn 로그를 남깁니다
     * (팀 경로의 STEP 4와 같은 기준).
     * PlayerCore가 없으면 PlayerCore를 한 번만 생성해 연결합니다.
     * Provider 엔티티는 Core가 있어야 존재할 수 있다는 것이 핵심 가정이므로, Core 없는 Provider 엔티티를
     * 발견하면 preventUpdate와 무관하게 즉시 Core를 만들어 연결합니다 (팀 경로의 Case 2(apiOnly)와 같은 기준).
     */
    private fun updateExistingPlayerApiSports(
        playerApiSports: PlayerApiSports,
        dto: PlayerApiSportsCreateDto,
    ): PlayerApiSports {
        if (playerApiSports.preventUpdate) {
            log.warn("Skip updating PlayerApiSports with preventUpdate=true: apiId={}", playerApiSports.apiId)
        } else {
            updatePlayerApiSports(playerApiSports, dto)
        }

        // PlayerCore가 없는 비정상 케이스 처리
        if (playerApiSports.playerCore == null) {
            playerApiSports.playerCore = playerCoreSyncService.savePlayerCore(dto)
        }

        return playerApiSports
    }

    /**
     * 새로운 PlayerApiSports 엔티티 생성 (PlayerCore 생성 포함, 팀 소속은 만들지 않음)
     */
    private fun createNewPlayerApiSports(dto: PlayerApiSportsCreateDto): PlayerApiSports {
        val savedPlayerCore = playerCoreSyncService.savePlayerCore(dto)
        return createApiSportsPlayerEntity(savedPlayerCore, dto)
    }

    /**
     * 영속 상태의 [PlayerCore]가 주어져야 합니다.
     */
    private fun createApiSportsPlayerEntity(
        savedPlayerCore: PlayerCore,
        dto: PlayerApiSportsCreateDto,
    ): PlayerApiSports {
        val photoUrl = photoUrlStrategy(dto)

        return PlayerApiSports(
            playerCore = savedPlayerCore,
            apiId = dto.apiId,
            name = dto.name,
            firstname = dto.firstname,
            lastname = dto.lastname,
            age = dto.age,
            nationality = dto.nationality,
            number = dto.number,
            position = dto.position,
            photo = photoUrl,
        )
    }

    private fun updatePlayerApiSports(
        playerApiSports: PlayerApiSports,
        dto: PlayerApiSportsCreateDto,
    ) {
        val photoUrl = photoUrlStrategy(dto)

        playerApiSports.apply {
            name = dto.name
            firstname = dto.firstname
            lastname = dto.lastname
            age = dto.age
            nationality = dto.nationality
            number = dto.number
            position = dto.position
            photo = photoUrl
        }
    }

    private fun photoUrlStrategy(dto: PlayerApiSportsCreateDto): String =
        if (StringUtils.hasText(dto.photo)) {
            dto.photo!!
        } else {
            formatApiSportsPlayerPhoto(dto.apiId!!)
        }
}
