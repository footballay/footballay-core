package com.footballay.core.infra.precheck.candidate

import com.footballay.core.infra.precheck.config.PrecheckProperties
import com.footballay.core.infra.precheck.model.PrecheckProvider
import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheck
import com.footballay.core.infra.precheck.persistence.entity.LeaguePrecheck
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckRepository
import com.footballay.core.infra.precheck.persistence.repository.FixturePrecheckTargetRepository
import com.footballay.core.infra.precheck.persistence.repository.LeaguePrecheckRepository
import com.footballay.core.infra.precheck.register.TargetRegistrationService
import com.footballay.core.infra.precheck.source.apisports.ApiSportsPrecheckClient
import com.footballay.core.infra.precheck.source.sportmonks.SportmonksClient
import com.footballay.core.logger
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 후보 경기 목록. 조회는 DB만 읽고, 외부 호출은 [refresh]를 명시적으로 부를 때만 합니다.
 * 갱신으로 등록된 경기의 킥오프가 바뀌면 그 target의 trigger도 다시 겁니다.
 */
@Service
class CandidateService(
    private val properties: PrecheckProperties,
    private val leagueRepository: LeaguePrecheckRepository,
    private val fixtureRepository: FixturePrecheckRepository,
    private val targetRepository: FixturePrecheckTargetRepository,
    private val registrationService: TargetRegistrationService,
    private val sportmonksClient: SportmonksClient,
    private val apiSportsClient: ApiSportsPrecheckClient,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = logger()

    fun leagues(): List<LeaguePrecheck> = leagueRepository.findAll().sortedBy { it.id }

    fun candidates(
        leaguePrecheckId: Long,
        from: Instant,
        to: Instant,
    ): CandidateList {
        val league = findLeague(leaguePrecheckId)
        val rows = fixtureRepository.findByLeagueIdAndKickoffAtBetweenOrderByKickoffAtAsc(league.id!!, from, to)
        return CandidateList(
            leaguePrecheckId = league.id!!,
            lastFetchedAt = fixtureRepository.findLastFetchedAt(league.id!!),
            sportmonks = rows.filter { it.provider == PrecheckProvider.SPORTMONKS },
            apisports = rows.filter { it.provider == PrecheckProvider.API_SPORTS },
        )
    }

    /** 두 provider의 시즌 일정을 받아 upsert합니다. 1분 안에 다시 부르면 호출하지 않습니다. */
    fun refresh(leaguePrecheckId: Long): RefreshResult {
        require(properties.enabled) { "precheck가 꺼져 있습니다(footballay.precheck.enabled=false)." }
        val league = findLeague(leaguePrecheckId)
        val now = Instant.now(clock)
        val lastFetchedAt = fixtureRepository.findLastFetchedAt(league.id!!)
        if (lastFetchedAt != null && Duration.between(lastFetchedAt, now) < REFRESH_GUARD) {
            return RefreshResult(refreshed = false, sportmonksCount = 0, apisportsCount = 0, errors = emptyList())
        }

        val errors = mutableListOf<String>()
        val smCandidates =
            runCatching { fetchSportmonks(league) }
                .onFailure { log.warn("Sportmonks schedule refresh failed. league={}", league.name, it) }
                .getOrElse {
                    errors += "SPORTMONKS:${it.message ?: it.javaClass.simpleName}"
                    emptyList()
                }
        val asCandidates =
            runCatching { fetchApiSports(league) }
                .onFailure { log.warn("ApiSports fixtures refresh failed. league={}", league.name, it) }
                .getOrElse {
                    errors += "API_SPORTS:${it.message ?: it.javaClass.simpleName}"
                    emptyList()
                }

        val rescheduled =
            transactionTemplate.execute {
                // 같은 트랜잭션에서 읽은 후보 엔티티를 upsert가 고치므로, 갱신 전 킥오프를 먼저 적어 둡니다.
                val targets = targetRepository.findWithFixturesByStatusIn(TargetRegistrationService.BEFORE_KICKOFF)
                val kickoffBefore = targets.associate { it.id!! to TargetRegistrationService.kickoffOf(it) }
                upsert(league, PrecheckProvider.SPORTMONKS, smCandidates, now)
                upsert(league, PrecheckProvider.API_SPORTS, asCandidates, now)
                targets
                    .filter { registrationService.rescheduleIfKickoffMoved(it, kickoffBefore[it.id], now) }
                    .map { it.id!! }
            }.orEmpty()
        log.info(
            "Precheck candidates refreshed. league={}, sm={}, as={}, errors={}, rescheduled={}",
            league.name,
            smCandidates.size,
            asCandidates.size,
            errors,
            rescheduled,
        )
        return RefreshResult(true, smCandidates.size, asCandidates.size, errors, rescheduled)
    }

    private fun fetchSportmonks(league: LeaguePrecheck): List<Candidate> {
        val call = sportmonksClient.fetchSeasonSchedule(league.sportmonksSeasonId)
        val response = call.response ?: error(call.errorCode ?: "UNKNOWN")
        return response.allFixtures().map { f ->
            val participants = f.participants.orEmpty()
            Candidate(
                providerFixtureId = f.id,
                kickoffAt = f.startingAtTimestamp?.let(Instant::ofEpochSecond),
                homeTeamName = participants.firstOrNull { it.meta?.location == "home" }?.name,
                awayTeamName = participants.firstOrNull { it.meta?.location == "away" }?.name,
            )
        }
    }

    private fun fetchApiSports(league: LeaguePrecheck): List<Candidate> {
        val call = apiSportsClient.fetchFixturesOfLeague(league.apisportsLeagueId, league.apisportsSeason)
        val response = call.response ?: error(call.errorCode ?: "UNKNOWN")
        if (call.errorCode != null) error(call.errorCode)
        return response.response.orEmpty().mapNotNull { f ->
            val id = f.fixture?.id ?: return@mapNotNull null
            Candidate(
                providerFixtureId = id,
                kickoffAt = f.fixture.timestamp?.let(Instant::ofEpochSecond),
                homeTeamName = f.teams?.home?.name,
                awayTeamName = f.teams?.away?.name,
            )
        }
    }

    private fun upsert(
        league: LeaguePrecheck,
        provider: PrecheckProvider,
        candidates: List<Candidate>,
        now: Instant,
    ) {
        if (candidates.isEmpty()) return
        val existing =
            fixtureRepository
                .findByProviderAndProviderFixtureIdIn(provider, candidates.map { it.providerFixtureId })
                .associateBy { it.providerFixtureId }
        val rows =
            candidates.map { c ->
                existing[c.providerFixtureId]?.apply {
                    kickoffAt = c.kickoffAt
                    homeTeamName = c.homeTeamName
                    awayTeamName = c.awayTeamName
                    fetchedAt = now
                } ?: FixturePrecheck(
                    league = league,
                    provider = provider,
                    providerFixtureId = c.providerFixtureId,
                    kickoffAt = c.kickoffAt,
                    homeTeamName = c.homeTeamName,
                    awayTeamName = c.awayTeamName,
                    fetchedAt = now,
                )
            }
        fixtureRepository.saveAll(rows)
    }

    private fun findLeague(id: Long): LeaguePrecheck =
        leagueRepository.findById(id).orElseThrow { NoSuchElementException("league_precheck $id 가 없습니다.") }

    private data class Candidate(
        val providerFixtureId: Long,
        val kickoffAt: Instant?,
        val homeTeamName: String?,
        val awayTeamName: String?,
    )

    companion object {
        val REFRESH_GUARD: Duration = Duration.ofMinutes(1)
    }
}

data class CandidateList(
    val leaguePrecheckId: Long,
    val lastFetchedAt: Instant?,
    val sportmonks: List<FixturePrecheck>,
    val apisports: List<FixturePrecheck>,
)

data class RefreshResult(
    val refreshed: Boolean,
    val sportmonksCount: Int,
    val apisportsCount: Int,
    val errors: List<String>,
    /** 이번 갱신에서 킥오프가 바뀌어 trigger를 다시 건 target id입니다. */
    val rescheduledTargetIds: List<Long> = emptyList(),
)
