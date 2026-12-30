package com.footballay.core.domain.facade

import com.footballay.core.common.result.DomainFail
import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.FixtureForms
import com.footballay.core.domain.playerform.PlayerFormReader
import com.footballay.core.domain.playerform.PlayerRecentForm
import org.springframework.stereotype.Service

@Service
class PlayerFormFacadeImpl(
    private val reader: PlayerFormReader,
) : PlayerFormFacade {
    override fun findFixtureForms(fixtureUid: String): DomainResult<FixtureForms, DomainFail> =
        reader.findForFixture(fixtureUid)

    override fun findPlayerForm(
        teamUid: String,
        playerUid: String,
    ): DomainResult<PlayerRecentForm, DomainFail> = reader.findForPlayer(teamUid, playerUid)
}
