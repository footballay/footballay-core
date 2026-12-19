package com.footballay.core.web.admin.precheck

import com.fasterxml.jackson.databind.ObjectMapper
import com.footballay.core.infra.precheck.candidate.CandidateService
import com.footballay.core.infra.precheck.candidate.RefreshResult
import com.footballay.core.infra.precheck.evaluate.PrecheckReportService
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.model.PrecheckTargetStatus
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckPollRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.poll.RawContent
import com.footballay.core.infra.precheck.quality.PrecheckQualityService
import com.footballay.core.infra.precheck.quality.PrecheckStatus
import com.footballay.core.infra.precheck.quality.PrecheckStatusService
import com.footballay.core.infra.precheck.quality.QualityData
import com.footballay.core.infra.precheck.raw.PrecheckRawStore
import com.footballay.core.infra.precheck.register.RegistrationResult
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.scheduler.PrecheckJobRegistrar
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant

/** Sportmonks 품질 사전 관찰(pre-check). 제거 가능한 실험 모듈입니다. */
@Tag(name = "Admin - Sportmonks Precheck", description = "Sportmonks vs ApiSports 사전 관찰")
@SecurityRequirement(name = "cookieAuth")
@RestController
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/api/v1/admin/precheck")
class AdminPrecheckController(
    private val candidateService: CandidateService,
    private val registrationService: TargetRegistrationService,
    private val targetRepository: FixturePrecheckTargetRepository,
    private val pollRepository: FixturePrecheckPollRepository,
    private val jobRegistrar: PrecheckJobRegistrar,
    private val reportService: PrecheckReportService,
    private val rawStore: PrecheckRawStore,
    private val objectMapper: ObjectMapper,
    private val qualityService: PrecheckQualityService,
    private val statusService: PrecheckStatusService,
) {
    @Operation(summary = "동작 상태: 설정, 상태별 target 수, 진행 중 target의 마지막 poll과 다음 실행, Sportmonks 최근 rate limit")
    @GetMapping("/status")
    fun status(): PrecheckStatus = statusService.status()

    @Operation(
        summary =
            "Sportmonks 데이터 품질 차트 데이터. 끝난(DONE) 경기만, 킥오프 기준 [from, to). " +
                "배열마다 경기 1개 = 1행이며 집계는 하지 않습니다",
    )
    @GetMapping("/quality")
    fun quality(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
    ): QualityData = qualityService.quality(from, to)

    @Operation(summary = "비교 리그 목록")
    @GetMapping("/leagues")
    fun leagues(): List<PrecheckLeagueResponse> = candidateService.leagues().map(PrecheckLeagueResponse::of)

    @Operation(summary = "저장된 후보 경기 (외부 호출 없음). 기간 기본값은 지금-12시간 ~ +7일")
    @GetMapping("/candidates")
    fun candidates(
        @RequestParam leaguePrecheckId: Long,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
    ): PrecheckCandidateListResponse {
        val now = Instant.now()
        val list =
            candidateService.candidates(
                leaguePrecheckId,
                from ?: now.minus(Duration.ofHours(12)),
                to ?: now.plus(Duration.ofDays(7)),
            )
        return PrecheckCandidateListResponse(
            list.leaguePrecheckId,
            list.lastFetchedAt,
            list.sportmonks.map(PrecheckCandidateResponse::of),
            list.apisports.map(PrecheckCandidateResponse::of),
        )
    }

    @Operation(summary = "후보 갱신 (Sportmonks 1회 + ApiSports 1회 호출, 1분 방어)")
    @PostMapping("/candidates/refresh")
    fun refresh(
        @RequestParam leaguePrecheckId: Long,
    ): RefreshResult = candidateService.refresh(leaguePrecheckId)

    @Operation(summary = "관측 대상 등록 (Quartz job 등록)")
    @PostMapping("/targets")
    fun register(
        @RequestBody request: PrecheckRegisterRequest,
    ): RegistrationResult =
        registrationService.register(request.sportmonksFixturePrecheckId, request.apisportsFixturePrecheckId)

    @Operation(summary = "관측 대상 목록. 리포트가 있으면 판정 요약(headline)을 붙입니다")
    @GetMapping("/targets")
    @Transactional(readOnly = true)
    fun targets(
        @RequestParam(required = false) status: PrecheckTargetStatus?,
    ): List<PrecheckTargetListItem> {
        val targets =
            if (status == null) {
                targetRepository.findAllWithFixtures()
            } else {
                targetRepository.findWithFixturesByStatusIn(listOf(status))
            }
        return targets.map { PrecheckTargetListItem.of(it, qualityService.headline(it)) }
    }

    @Operation(summary = "관측 대상 상세 (Quartz trigger 다음 실행 시각 포함)")
    @GetMapping("/targets/{targetId}")
    @Transactional(readOnly = true)
    fun target(
        @PathVariable targetId: Long,
    ): PrecheckTargetResponse {
        val target =
            targetRepository.findWithFixturesById(targetId) ?: throw NoSuchElementException("target $targetId 가 없습니다.")
        return PrecheckTargetResponse.of(target, jobRegistrar.triggerSummaries(targetId))
    }

    @Operation(summary = "관측 대상 취소 (poll 기록은 보존)")
    @PostMapping("/targets/{targetId}/cancel")
    fun cancel(
        @PathVariable targetId: Long,
    ): Map<String, Any> {
        val target = registrationService.cancel(targetId)
        return mapOf("id" to target.id!!, "status" to target.status)
    }

    @Operation(summary = "poll 기록 (원문 제외)")
    @GetMapping("/targets/{targetId}/polls")
    fun polls(
        @PathVariable targetId: Long,
        @RequestParam(required = false) provider: PrecheckProvider?,
    ): List<PrecheckPollResponse> = pollRepository.findRows(targetId, provider).map(PrecheckPollResponse::of)

    @Operation(summary = "저장된 판정 리포트. 경기 종료 관측과 POST 체크포인트마다 갱신됩니다. 아직 없으면 204")
    @GetMapping("/targets/{targetId}/report")
    fun report(
        @PathVariable targetId: Long,
    ): ResponseEntity<PrecheckReportResponse> {
        val saved = reportService.saved(targetId) ?: return ResponseEntity.noContent().build()
        return ResponseEntity.ok(PrecheckReportResponse(saved.computedAt, objectMapper.readTree(saved.json)))
    }

    @Operation(summary = "판정 리포트를 지금 다시 계산해 저장 (S3 원문 전체를 읽음, 외부 API 호출 없음)")
    @PostMapping("/targets/{targetId}/report/recompute")
    fun recompute(
        @PathVariable targetId: Long,
    ): PrecheckReportResponse {
        val saved = reportService.computeAndSave(targetId)
        return PrecheckReportResponse(saved.computedAt, objectMapper.readTree(saved.json))
    }

    @Operation(summary = "poll 원문 JSON (S3에서 읽음)")
    @GetMapping("/polls/{pollId}/raw", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun raw(
        @PathVariable pollId: Long,
    ): ResponseEntity<String> {
        val poll = pollRepository.findById(pollId).orElseThrow { NoSuchElementException("poll $pollId 가 없습니다.") }
        val key = poll.rawObjectKey ?: return ResponseEntity.noContent().build()
        return ResponseEntity.ok(RawContent.gunzip(rawStore.get(key)))
    }

    @ExceptionHandler(NoSuchElementException::class)
    fun notFound(e: NoSuchElementException) =
        ResponseEntity.status(HttpStatus.NOT_FOUND).body(
            mapOf(
                "message" to e.message,
            ),
        )

    @ExceptionHandler(IllegalArgumentException::class)
    fun badRequest(e: IllegalArgumentException) =
        ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
            mapOf(
                "message" to e.message,
            ),
        )

    @ExceptionHandler(IllegalStateException::class)
    fun conflict(e: IllegalStateException) =
        ResponseEntity.status(HttpStatus.CONFLICT).body(
            mapOf(
                "message" to e.message,
            ),
        )
}
