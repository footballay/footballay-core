package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.persistence.entity.LeaguePrecheck
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface LeaguePrecheckRepository : JpaRepository<LeaguePrecheck, Long>
