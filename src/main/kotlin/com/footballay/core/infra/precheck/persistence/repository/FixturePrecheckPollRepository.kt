package com.footballay.core.infra.precheck.persistence.repository

import com.footballay.core.infra.precheck.persistence.entity.FixturePrecheckPoll
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface FixturePrecheckPollRepository : JpaRepository<FixturePrecheckPoll, Long>
