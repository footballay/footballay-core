package com.footballay.core.domain.football.external;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import com.footballay.core.domain.football.external.FootballApiCacheService;
import com.footballay.core.domain.football.external.fetch.ApiCallService;
import com.footballay.core.domain.football.external.fetch.response.StandingsResponse;
import com.footballay.core.domain.football.persistence.League;
import com.footballay.core.domain.football.persistence.Team;
import com.footballay.core.domain.football.persistence.standings.Standing;
import com.footballay.core.domain.football.repository.LeagueRepository;
import com.footballay.core.domain.football.repository.TeamRepository;
import com.footballay.core.domain.football.repository.standings.StandingsRepository;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.footballay.core.domain.football.external.MockStandingsResponseBuilder.buildMockStandingsResponse;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@Transactional
@SpringBootTest
@Disabled("Standing feature will be reimplemented in Kotlin project migration")
public class FootballApiCacheServiceStandingMockTest {

    private static final Logger log = LoggerFactory.getLogger(FootballApiCacheServiceStandingMockTest.class);

    @Autowired
    private FootballApiCacheService footballApiCacheService;

    final long LEAGUE_ID = 1L;
    final int LEAGUE_CURRENT_SEASON = 2025;
    final long[] TEAM_IDS = new long[]{11,12,13};

    static private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Autowired
    private StandingsRepository standingsRepository;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private TeamRepository teamRepository;

    @MockitoBean
    private ApiCallService apiCallService;

    @DisplayName("mock 응답을 사용해 Standing Cache 성공")
    @Test
    void successCacheStandingWithMockResponse() throws JacksonException {
        // given
        MockLeagueTeam mockLeagueTeam = createMockLeagueTeam();
        League league = mockLeagueTeam.league;
        long leagueId = league.getLeagueId();
        int season = league.getCurrentSeason();

        StandingsResponse mockResponse = buildMockStandingsResponse(league, mockLeagueTeam.teams);
        when(apiCallService.standings(eq(leagueId),eq(season)))
                .thenReturn(mockResponse);

        // when
        StandingsResponse response = apiCallService.standings(leagueId, season);
        log.info("Mock StandingsResponse: {}", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(response.getStandingData()));
        Standing savedStanding = footballApiCacheService.cacheStandingOfLeague(league.getLeagueId());

        // then
        List<Standing> all = standingsRepository.findAll();
        assertThat(all).hasSize(1);
        Standing foundStanding = all.get(0);
        assertThat(foundStanding.getStandingTeams()).hasSize(3);
        for(var standingTeam : foundStanding.getStandingTeams()) {
            assertThat(standingTeam.getStanding()).isEqualTo(foundStanding);
        }
    }

    protected MockLeagueTeam createMockLeagueTeam() {
        League mockLeague = League.builder()
                .leagueId(LEAGUE_ID)
                .available(true)
                .name("LeagueOne")
                .koreanName("리그원")
                .currentSeason(LEAGUE_CURRENT_SEASON)
                .build();
        mockLeague = leagueRepository.save(mockLeague);

        Team[] teams = new Team[TEAM_IDS.length];
        for(int i = 0 ; i < TEAM_IDS.length ; i++) {
            Team meckTeam = Team.builder()
                    .id(TEAM_IDS[i])
                    .name("team_" + TEAM_IDS[i])
                    .koreanName("팀" + TEAM_IDS[i])
                    .logo("mock://mockdom.com/team/" + TEAM_IDS[i])
                    .build();
            teams[i] = teamRepository.save(meckTeam);
        }

        return new MockLeagueTeam(mockLeague, teams);
    }

    private static class MockLeagueTeam {
        final League league;
        final Team[] teams;

        public MockLeagueTeam(League league, Team... teams) {
            this.league = league;
            this.teams = teams;
        }

        public League getLeague() {
            return league;
        }

        public Team[] getTeams() {
            return teams;
        }
    }
}
