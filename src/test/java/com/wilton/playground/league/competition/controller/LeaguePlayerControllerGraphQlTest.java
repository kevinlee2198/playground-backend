package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.controller.dto.LeaguePlayerGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.PlaceholderHasReferencesException;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeaguePlayerController.class)
class LeaguePlayerControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long TEAM_ID = 50L;
    private static final Long PLAYER_ID = 300L;
    private static final Long OTHER_PLAYER_ID = 301L;
    private static final Long USER_ID = 500L;

    @MockitoBean
    private LeaguePlayerService leaguePlayerService;

    @MockitoBean
    private LeagueService leagueService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private LeaguePlayer buildPlaceholder(Long id) {
        LeaguePlayer p = new LeaguePlayer();
        p.setId(id);
        p.setLeagueId(LEAGUE_ID);
        p.setUserId(null);
        p.setDisplayName("Ghost");
        p.setStatus(PlayerStatus.ACTIVE);
        return p;
    }

    private LeagueTeamRoster buildRosterEntry(Long id, Long teamId, Long playerId) {
        LeagueTeamRoster r = new LeagueTeamRoster();
        r.setId(id);
        r.setTeamId(teamId);
        r.setPlayerId(playerId);
        r.setAddedAt(Instant.parse("2026-04-01T00:00:00Z"));
        return r;
    }

    private void stubPlayerConverter() {
        when(conversionService.convert(any(LeaguePlayer.class), eq(LeaguePlayerGraphQLDto.class)))
                .thenAnswer(a -> {
                    LeaguePlayer src = a.getArgument(0);
                    LeaguePlayerGraphQLDto dto = new LeaguePlayerGraphQLDto();
                    dto.setId(src.getId());
                    dto.setLeagueId(src.getLeagueId());
                    dto.setUserId(src.getUserId());
                    dto.setDisplayName(src.getDisplayName());
                    dto.setStatus(src.getStatus());
                    return dto;
                });
    }

    private void stubRosterConverter() {
        when(conversionService.convert(any(LeagueTeamRoster.class), eq(LeagueTeamRosterGraphQLDto.class)))
                .thenAnswer(a -> {
                    LeagueTeamRoster src = a.getArgument(0);
                    LeagueTeamRosterGraphQLDto dto = new LeagueTeamRosterGraphQLDto();
                    dto.setId(src.getId());
                    dto.setTeamId(src.getTeamId());
                    dto.setPlayerId(src.getPlayerId());
                    dto.setAddedAt(src.getAddedAt());
                    dto.setRemovedAt(src.getRemovedAt());
                    return dto;
                });
    }

    private void stubCreatePlaceholderConverter() {
        when(conversionService.convert(any(), eq(CreateLeaguePlaceholderPlayerRequest.class)))
                .thenAnswer(a -> new CreateLeaguePlaceholderPlayerRequest(LEAGUE_ID, "Ghost"));
    }

    private void stubUpdatePlaceholderConverter() {
        when(conversionService.convert(any(), eq(UpdateLeaguePlaceholderPlayerRequest.class)))
                .thenAnswer(a -> new UpdateLeaguePlaceholderPlayerRequest(PLAYER_ID, "Renamed"));
    }

    @Test
    void createPlaceholder_happyPath_returnsResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubPlayerConverter();
        stubCreatePlaceholderConverter();
        when(leaguePlayerService.createPlaceholder(
                        any(CreateLeaguePlaceholderPlayerRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildPlaceholder(PLAYER_ID));

        graphQlTester
                .document("""
                        mutation { createLeaguePlaceholderPlayer(input: { leagueId: "100", displayName: "Ghost" }) {
                          __typename
                          ... on CreateLeaguePlaceholderPlayerResponse { player { id displayName } }
                        } }
                        """)
                .execute()
                .path("createLeaguePlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("CreateLeaguePlaceholderPlayerResponse")
                .path("createLeaguePlaceholderPlayer.player.id")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void deletePlaceholder_hasReferences_returnsPlaceholderHasReferencesError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        org.mockito.Mockito.doThrow(new PlaceholderHasReferencesException(PLAYER_ID, 3L))
                .when(leaguePlayerService)
                .deletePlaceholder(eq(PLAYER_ID), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation { deleteLeaguePlaceholderPlayer(playerId: "300") {
                          __typename
                          ... on PlaceholderHasReferencesError { message playerId referenceCount }
                        } }
                        """)
                .execute()
                .path("deleteLeaguePlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("PlaceholderHasReferencesError")
                .path("deleteLeaguePlaceholderPlayer.referenceCount")
                .entity(Integer.class)
                .isEqualTo(3);
    }

    @Test
    void addLeaguePlayerToTeam_happyPath_returnsResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubRosterConverter();
        when(leaguePlayerService.addPlayerToTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(buildRosterEntry(999L, TEAM_ID, PLAYER_ID));

        graphQlTester
                .document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "50", playerId: "300" }) {
                          __typename
                          ... on AddLeaguePlayerToTeamResponse { rosterEntry { id } }
                        } }
                        """)
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("AddLeaguePlayerToTeamResponse");
    }

    @Test
    void addLeaguePlayerToTeam_crossLeaguePlayer_returnsCrossLeaguePlayerError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leaguePlayerService.addPlayerToTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new CrossLeaguePlayerException(PLAYER_ID, LEAGUE_ID));

        graphQlTester
                .document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "50", playerId: "300" }) {
                          __typename
                          ... on CrossLeaguePlayerError { playerId leagueId }
                        } }
                        """)
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("CrossLeaguePlayerError")
                .path("addLeaguePlayerToTeam.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void addLeaguePlayerToTeam_archivedTeam_returnsArchivedLeagueTeamError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leaguePlayerService.addPlayerToTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new ArchivedLeagueTeamException(TEAM_ID));

        graphQlTester
                .document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "50", playerId: "300" }) {
                          __typename
                          ... on ArchivedLeagueTeamError { teamId }
                        } }
                        """)
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("ArchivedLeagueTeamError")
                .path("addLeaguePlayerToTeam.teamId")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void removeLeaguePlayerFromTeam_archivedTeam_returnsArchivedLeagueTeamError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leaguePlayerService.removePlayerFromTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new ArchivedLeagueTeamException(TEAM_ID));

        graphQlTester
                .document("""
                        mutation { removeLeaguePlayerFromTeam(input: { teamId: "50", playerId: "300" }) {
                          __typename
                          ... on ArchivedLeagueTeamError { teamId }
                        } }
                        """)
                .execute()
                .path("removeLeaguePlayerFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("ArchivedLeagueTeamError");
    }

    @Test
    void swapLeagueTeamPlayer_happyPath_returnsResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubRosterConverter();
        LeagueTeamRoster removed = buildRosterEntry(888L, TEAM_ID, PLAYER_ID);
        removed.setRemovedAt(Instant.parse("2026-04-02T00:00:00Z"));
        LeagueTeamRoster added = buildRosterEntry(889L, TEAM_ID, OTHER_PLAYER_ID);
        when(leaguePlayerService.swapTeamPlayer(
                        eq(TEAM_ID), eq(PLAYER_ID), eq(OTHER_PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(new SwapLeagueTeamPlayerResult(removed, added));

        graphQlTester
                .document("""
                        mutation { swapLeagueTeamPlayer(input: { teamId: "50", fromPlayerId: "300", toPlayerId: "301" }) {
                          __typename
                          ... on SwapLeagueTeamPlayerResponse {
                            removedEntry { id removedAt }
                            addedEntry { id removedAt }
                          }
                        } }
                        """)
                .execute()
                .path("swapLeagueTeamPlayer.__typename")
                .entity(String.class)
                .isEqualTo("SwapLeagueTeamPlayerResponse")
                .path("swapLeagueTeamPlayer.addedEntry.removedAt")
                .valueIsNull();
    }

    @Test
    void removeLeaguePlayer_happyPath_returnsResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubPlayerConverter();
        LeaguePlayer removed = buildPlaceholder(PLAYER_ID);
        removed.setStatus(PlayerStatus.REMOVED);
        removed.setUserId(USER_ID);
        when(leaguePlayerService.removePlayer(eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(removed);

        graphQlTester
                .document("""
                        mutation { removeLeaguePlayer(input: { playerId: "300" }) {
                          __typename
                          ... on RemoveLeaguePlayerResponse { player { id status } }
                        } }
                        """)
                .execute()
                .path("removeLeaguePlayer.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeaguePlayerResponse")
                .path("removeLeaguePlayer.player.status")
                .entity(String.class)
                .isEqualTo("REMOVED");
    }

    @Test
    void updatePlaceholder_happyPath_returnsResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubPlayerConverter();
        stubUpdatePlaceholderConverter();
        LeaguePlayer renamed = buildPlaceholder(PLAYER_ID);
        renamed.setDisplayName("Renamed");
        when(leaguePlayerService.updatePlaceholder(
                        any(UpdateLeaguePlaceholderPlayerRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(renamed);

        graphQlTester
                .document("""
                        mutation { updateLeaguePlaceholderPlayer(input: { playerId: "300", displayName: "Renamed" }) {
                          __typename
                          ... on UpdateLeaguePlaceholderPlayerResponse { player { id displayName } }
                        } }
                        """)
                .execute()
                .path("updateLeaguePlaceholderPlayer.__typename")
                .entity(String.class)
                .isEqualTo("UpdateLeaguePlaceholderPlayerResponse")
                .path("updateLeaguePlaceholderPlayer.player.displayName")
                .entity(String.class)
                .isEqualTo("Renamed");
    }

    // ============================================================================
    // Archived league: the exception's league id is echoed, never an input id
    // ============================================================================

    @Test
    void createLeaguePlaceholderPlayer_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        stubCreatePlaceholderConverter();
        when(leaguePlayerService.createPlaceholder(
                        any(CreateLeaguePlaceholderPlayerRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "createLeaguePlaceholderPlayer(input: { leagueId: \"100\", displayName: \"Ghost\" })",
                "createLeaguePlaceholderPlayer");
    }

    @Test
    void updateLeaguePlaceholderPlayer_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        stubUpdatePlaceholderConverter();
        when(leaguePlayerService.updatePlaceholder(
                        any(UpdateLeaguePlaceholderPlayerRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "updateLeaguePlaceholderPlayer(input: { playerId: \"300\", displayName: \"Renamed\" })",
                "updateLeaguePlaceholderPlayer");
    }

    @Test
    void deleteLeaguePlaceholderPlayer_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        doThrow(new LeagueArchivedException(LEAGUE_ID))
                .when(leaguePlayerService)
                .deletePlaceholder(eq(PLAYER_ID), any(PlaygroundPrincipal.class));

        assertLeagueArchived("deleteLeaguePlaceholderPlayer(playerId: \"300\")", "deleteLeaguePlaceholderPlayer");
    }

    @Test
    void addLeaguePlayerToTeam_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        when(leaguePlayerService.addPlayerToTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "addLeaguePlayerToTeam(input: { teamId: \"50\", playerId: \"300\" })", "addLeaguePlayerToTeam");
    }

    @Test
    void removeLeaguePlayerFromTeam_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        when(leaguePlayerService.removePlayerFromTeam(eq(TEAM_ID), eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "removeLeaguePlayerFromTeam(input: { teamId: \"50\", playerId: \"300\" })",
                "removeLeaguePlayerFromTeam");
    }

    @Test
    void swapLeagueTeamPlayer_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        when(leaguePlayerService.swapTeamPlayer(
                        eq(TEAM_ID), eq(PLAYER_ID), eq(OTHER_PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "swapLeagueTeamPlayer(input: { teamId: \"50\", fromPlayerId: \"300\", toPlayerId: \"301\" })",
                "swapLeagueTeamPlayer");
    }

    @Test
    void removeLeaguePlayer_leagueArchived_returnsLeagueArchivedError() {
        authenticate();
        when(leaguePlayerService.removePlayer(eq(PLAYER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived("removeLeaguePlayer(input: { playerId: \"300\" })", "removeLeaguePlayer");
    }

    private void authenticate() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
    }

    private void assertLeagueArchived(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename ... on LeagueArchivedError { message leagueId } } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path(field + ".leagueId")
                .entity(String.class)
                .isEqualTo("100")
                .path(field + ".message")
                .entity(String.class)
                .isEqualTo("League 100 is archived");
    }
}
