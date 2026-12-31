package com.footballay.core.infra.playerform

import com.footballay.core.domain.playerform.port.CoreNameLookupPort
import com.footballay.core.domain.playerform.port.CoreRef
import com.footballay.core.infra.persistence.core.repository.LeagueCoreRepository
import com.footballay.core.infra.persistence.core.repository.PlayerCoreRepository
import com.footballay.core.infra.persistence.core.repository.TeamCoreRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
class CoreNameLookupAdapter(
    private val playerCoreRepository: PlayerCoreRepository,
    private val teamCoreRepository: TeamCoreRepository,
    private val leagueCoreRepository: LeagueCoreRepository,
) : CoreNameLookupPort {
    @Transactional(readOnly = true)
    override fun findPlayer(uid: String): CoreRef? =
        playerCoreRepository.findByUid(uid)?.let { p -> p.id?.let { CoreRef(it, p.uid, p.name) } }

    @Transactional(readOnly = true)
    override fun findTeam(uid: String): CoreRef? =
        teamCoreRepository.findByUid(uid)?.let { t -> t.id?.let { CoreRef(it, t.uid, t.name) } }

    @Transactional(readOnly = true)
    override fun findPlayers(ids: Collection<Long>): Map<Long, CoreRef> =
        if (ids.isEmpty()) {
            emptyMap()
        } else {
            playerCoreRepository
                .findAllById(ids.toSet())
                .mapNotNull { p -> p.id?.let { CoreRef(it, p.uid, p.name) } }
                .associateBy { it.id }
        }

    @Transactional(readOnly = true)
    override fun findTeams(ids: Collection<Long>): Map<Long, CoreRef> =
        if (ids.isEmpty()) {
            emptyMap()
        } else {
            teamCoreRepository
                .findAllById(ids.toSet())
                .mapNotNull { t -> t.id?.let { CoreRef(it, t.uid, t.name) } }
                .associateBy { it.id }
        }

    @Transactional(readOnly = true)
    override fun findLeagues(ids: Collection<Long>): Map<Long, CoreRef> =
        if (ids.isEmpty()) {
            emptyMap()
        } else {
            leagueCoreRepository
                .findAllById(ids.toSet())
                .mapNotNull { l -> l.id?.let { CoreRef(it, l.uid, l.name) } }
                .associateBy { it.id }
        }
}
