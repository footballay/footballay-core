package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerForms
import com.footballay.core.domain.playerform.TeamForms
import org.springframework.stereotype.Service

@Service
class PlayerFormFacadeImpl(
    private val reader: PlayerFormReader,
) : PlayerFormFacade {
    override fun findFixtureForms(fixtureUid: String): DomainResult<FixtureForms, DomainFail> =
        reader.findForFixture(fixtureUid)

    override fun findTeamForms(teamUid: String): DomainResult<TeamForms, DomainFail> = reader.findForTeam(teamUid)

    override fun findPlayerForms(playerUid: String): DomainResult<PlayerForms, DomainFail> =
        reader.findForPlayer(playerUid)
}
