package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.query.ScrollSubrange;

/**
 * Direct-instantiation tests for the {@code League.teams(seasonId)} field resolver. Lives
 * outside {@code @GraphQlTest} because the end-to-end query (`query { league(...) { teams(...) } }`)
 * requires loading LeagueController, which adds unrelated mocking burden.
 */
class LeagueTeamControllerCrossLeagueTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long SEASON_ID = 10L;
    private static final Long CROSS_LEAGUE_SEASON_ID = 11L;
    private static final Long TEAM_ID = 50L;

    @Mock
    private LeagueTeamService leagueTeamService;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private ConversionService conversionService;

    private LeagueTeamController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new LeagueTeamController(
                leagueTeamService, seasonRepository, rosterRepository, playgroundUserService, conversionService);
    }

    private LeagueGraphQLDto leagueDto(Long leagueId) {
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(leagueId);
        return dto;
    }

    private Season season(Long seasonId, Long leagueId) {
        Season s = new Season();
        s.setId(seasonId);
        s.setLeagueId(leagueId);
        return s;
    }

    private LeagueTeam team(Long teamId, Long seasonId) {
        LeagueTeam t = new LeagueTeam();
        t.setId(teamId);
        t.setSeasonId(seasonId);
        t.setName("Reds");
        return t;
    }

    @Test
    void leagueTeams_seasonBelongsToAnotherLeague_returnsEmptyAndSkipsServiceCall() {
        // Season 11 exists, but its leagueId is OTHER_LEAGUE_ID (not the source League 100).
        when(seasonRepository.findById(CROSS_LEAGUE_SEASON_ID))
                .thenReturn(Optional.of(season(CROSS_LEAGUE_SEASON_ID, OTHER_LEAGUE_ID)));

        Window<LeagueTeamGraphQLDto> result = controller.leagueTeams(
                leagueDto(LEAGUE_ID), CROSS_LEAGUE_SEASON_ID, ScrollSubrange.create(null, 20, true));

        assertThat(result.getContent()).isEmpty();
        verify(leagueTeamService, never()).findBySeason(anyLong(), any());
    }

    @Test
    void leagueTeams_seasonDoesNotExist_returnsEmptyAndSkipsServiceCall() {
        when(seasonRepository.findById(CROSS_LEAGUE_SEASON_ID)).thenReturn(Optional.empty());

        Window<LeagueTeamGraphQLDto> result = controller.leagueTeams(
                leagueDto(LEAGUE_ID), CROSS_LEAGUE_SEASON_ID, ScrollSubrange.create(null, 20, true));

        assertThat(result.getContent()).isEmpty();
        verify(leagueTeamService, never()).findBySeason(anyLong(), any());
    }

    @Test
    void leagueTeams_seasonBelongsToSameLeague_returnsTeams() {
        when(seasonRepository.findById(SEASON_ID)).thenReturn(Optional.of(season(SEASON_ID, LEAGUE_ID)));
        when(conversionService.convert(any(LeagueTeam.class), eq(LeagueTeamGraphQLDto.class)))
                .thenAnswer(a -> {
                    LeagueTeam t = a.getArgument(0);
                    LeagueTeamGraphQLDto dto = new LeagueTeamGraphQLDto();
                    dto.setId(t.getId());
                    dto.setSeasonId(t.getSeasonId());
                    dto.setName(t.getName());
                    return dto;
                });
        when(leagueTeamService.findBySeason(eq(SEASON_ID), any()))
                .thenReturn(Window.from(List.of(team(TEAM_ID, SEASON_ID)), ScrollPosition::offset, false));

        Window<LeagueTeamGraphQLDto> result =
                controller.leagueTeams(leagueDto(LEAGUE_ID), SEASON_ID, ScrollSubrange.create(null, 20, true));

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getId()).isEqualTo(TEAM_ID);
    }
}
