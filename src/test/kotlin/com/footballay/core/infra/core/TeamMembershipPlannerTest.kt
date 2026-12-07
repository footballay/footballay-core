package com.footballay.core.infra.core

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

internal class TeamMembershipPlannerTest {
    @Test
    fun `기존 소속이 없으면 명단 전체가 추가 대상이고 absent는 없다`() {
        val plan = TeamMembershipPlanner.plan(existingPlayerIds = emptySet(), incomingPlayerIds = setOf(1L, 2L))

        assertThat(plan.toAdd).containsExactlyInAnyOrder(1L, 2L)
        assertThat(plan.absent).isEmpty()
    }

    @Test
    fun `명단이 비어 있으면 기존 소속 전체가 absent이고 추가 대상은 없다`() {
        val plan = TeamMembershipPlanner.plan(existingPlayerIds = setOf(1L, 2L), incomingPlayerIds = emptySet())

        assertThat(plan.toAdd).isEmpty()
        assertThat(plan.absent).containsExactlyInAnyOrder(1L, 2L)
    }

    @Test
    fun `기존 소속과 명단이 같으면 변경이 없다`() {
        val plan = TeamMembershipPlanner.plan(existingPlayerIds = setOf(1L, 2L), incomingPlayerIds = setOf(2L, 1L))

        assertThat(plan.toAdd).isEmpty()
        assertThat(plan.absent).isEmpty()
    }

    @Test
    fun `명단이 기존 소속의 부분집합이면 나머지가 absent이다 - 경기 명단 케이스`() {
        val plan =
            TeamMembershipPlanner.plan(
                existingPlayerIds = (1L..30L).toSet(),
                incomingPlayerIds = (1L..20L).toSet(),
            )

        assertThat(plan.toAdd).isEmpty()
        assertThat(plan.absent).containsExactlyInAnyOrderElementsOf((21L..30L).toSet())
    }

    @Test
    fun `일부 겹치면 새 선수는 toAdd, 빠진 선수는 absent로 나뉜다`() {
        val plan = TeamMembershipPlanner.plan(existingPlayerIds = setOf(1L, 2L, 3L), incomingPlayerIds = setOf(2L, 3L, 4L))

        assertThat(plan.toAdd).containsExactly(4L)
        assertThat(plan.absent).containsExactly(1L)
    }

    @Test
    fun `출처별로 absent 제거 정책이 다르다`() {
        assertThat(PlayerSyncSource.SQUAD.removesAbsentMembers).isTrue()
        assertThat(PlayerSyncSource.MATCH_LINEUP.removesAbsentMembers).isFalse()
    }
}
