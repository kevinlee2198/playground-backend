package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueGameRole;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.security.CommunityRoles;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class ViewerLeagueRoleContributorTest {

    private static final Long GAME_ID = 100L;
    private static final Long LEAGUE_ID = 200L;
    private static final Long TEAM_ID = 400L;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private LeagueService leagueService;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private LeaguePrincipalAttributes principalAttributes;

    private final PlaygroundPrincipal principal = TestConstants.principal(10L);
    private ViewerLeagueRoleContributor contributor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        contributor = new ViewerLeagueRoleContributor(
                leagueRepository, leagueService, gameSideRepository, principalAttributes);
        League league = new League();
        league.setId(LEAGUE_ID);
        when(leagueRepository.findAllById(any())).thenReturn(List.of(league));
        when(gameSideRepository.findByGame_IdIn(any())).thenReturn(List.of(leagueSide()));
        when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
        when(gameSideRepository.findGameIdsWhereUserIsRosterMember(any(), any()))
                .thenReturn(Set.of());
        when(principalAttributes.captainOfLeagueTeamIds(any())).thenReturn(Set.of());
        stubRoles(Map.of(LEAGUE_ID, MembershipRole.MEMBER));
    }

    @Test
    void nullPrincipal_returnsNull() {
        assertThat(roleIn(LEAGUE_ID, null)).isNull();
        verifyNoInteractions(leagueService);
    }

    @Test
    void nonLeagueGame_returnsNull() {
        assertThat(roleIn(null, principal)).isNull();
    }

    @Test
    void unreadableLeague_returnsNull_evenForRosteredCaptainWithMembership() {
        when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());
        onTheRoster();
        captain();

        assertThat(roleIn(LEAGUE_ID, principal)).isNull();
    }

    @Test
    void leagueAdmin_returnsADMIN() {
        stubRoles(Map.of(LEAGUE_ID, MembershipRole.ADMIN));

        assertThat(roleIn(LEAGUE_ID, principal)).isEqualTo(LeagueGameRole.ADMIN);
    }

    @Test
    void captain_returnsCAPTAIN() {
        captain();

        assertThat(roleIn(LEAGUE_ID, principal)).isEqualTo(LeagueGameRole.CAPTAIN);
    }

    @Test
    void participant_returnsPARTICIPANT() {
        onTheRoster();

        assertThat(roleIn(LEAGUE_ID, principal)).isEqualTo(LeagueGameRole.PARTICIPANT);
    }

    @Test
    void rosteredWithoutActiveMembership_returnsNull() {
        stubRoles(Map.of());
        onTheRoster();
        captain();

        assertThat(roleIn(LEAGUE_ID, principal)).isNull();
    }

    @Test
    void memberWithNoRelationshipToGame_returnsNull() {
        assertThat(roleIn(LEAGUE_ID, principal)).isNull();
    }

    private LeagueGameRole roleIn(Long leagueId, PlaygroundPrincipal viewer) {
        GameGraphQLDto game = new GameGraphQLDto();
        game.setId(GAME_ID);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setLeagueId(leagueId);
        Map<GameGraphQLDto, LeagueGameRole> roles = contributor.viewerLeagueRole(List.of(game), viewer);
        assertThat(roles).containsKey(game);
        return roles.get(game);
    }

    private void stubRoles(Map<Long, MembershipRole> leagueRoles) {
        when(principalAttributes.communityRoles(any())).thenReturn(new CommunityRoles(leagueRoles, Map.of(), Set.of()));
    }

    private void onTheRoster() {
        when(gameSideRepository.findGameIdsWhereUserIsRosterMember(any(), eq(10L)))
                .thenReturn(Set.of(GAME_ID));
    }

    private void captain() {
        when(principalAttributes.captainOfLeagueTeamIds(any())).thenReturn(Set.of(TEAM_ID));
    }

    private static GameSide leagueSide() {
        Game game = new Game();
        game.setId(GAME_ID);
        GameSide side = new GameSide();
        side.setId(500L);
        side.setLeagueTeamId(TEAM_ID);
        side.setGame(game);
        return side;
    }
}
