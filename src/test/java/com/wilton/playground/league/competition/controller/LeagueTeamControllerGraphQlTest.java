package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import com.wilton.playground.league.exception.CaptainNotRosteredException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeagueTeamController.class)
class LeagueTeamControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;
    private static final Long SOURCE_SEASON_ID = 12L;
    private static final Long TEAM_ID = 50L;
    private static final Long CAPTAIN_USER_ID = 500L;

    @MockitoBean
    private LeagueTeamService leagueTeamService;

    @MockitoBean
    private SeasonRepository seasonRepository;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    private LeagueTeam buildTeam(Long id, Long seasonId, String name) {
        LeagueTeam t = new LeagueTeam();
        t.setId(id);
        t.setSeasonId(seasonId);
        t.setName(name);
        t.setColor("blue");
        return t;
    }

    private void stubTeamConverter() {
        when(conversionService.convert(any(LeagueTeam.class), eq(LeagueTeamGraphQLDto.class)))
                .thenAnswer(a -> {
                    LeagueTeam src = a.getArgument(0);
                    LeagueTeamGraphQLDto dto = new LeagueTeamGraphQLDto();
                    dto.setId(src.getId());
                    dto.setSeasonId(src.getSeasonId());
                    dto.setName(src.getName());
                    dto.setColor(src.getColor());
                    dto.setCaptainUserId(src.getCaptainUserId());
                    dto.setArchivedAt(src.getArchivedAt());
                    dto.setVersion(src.getVersion());
                    return dto;
                });
    }

    private void stubCreateTeamRequestConverter() {
        when(conversionService.convert(any(), eq(CreateLeagueTeamRequest.class)))
                .thenAnswer(a -> new CreateLeagueTeamRequest(SEASON_ID, "Reds", "red"));
    }

    private void stubUpdateTeamRequestConverter(Long expectedVersion) {
        when(conversionService.convert(any(), eq(UpdateLeagueTeamRequest.class)))
                .thenAnswer(a -> new UpdateLeagueTeamRequest(TEAM_ID, "New", null, expectedVersion));
    }

    private void stubCopyRequestConverter(boolean dryRun, boolean carryCaptains) {
        when(conversionService.convert(any(), eq(CopyTeamsRequest.class)))
                .thenAnswer(a -> new CopyTeamsRequest(SOURCE_SEASON_ID, SEASON_ID, List.of(), carryCaptains, dryRun));
    }

    @Test
    void createLeagueTeam_happyPath_returnsCreateLeagueTeamResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubTeamConverter();
        stubCreateTeamRequestConverter();
        when(leagueTeamService.createTeam(any(CreateLeagueTeamRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildTeam(TEAM_ID, SEASON_ID, "Reds"));

        graphQlTester
                .document("""
                        mutation { createLeagueTeam(input: { seasonId: "10", name: "Reds", color: "red" }) {
                          __typename
                          ... on CreateLeagueTeamResponse { team { id name color } }
                        } }
                        """)
                .execute()
                .path("createLeagueTeam.__typename")
                .entity(String.class)
                .isEqualTo("CreateLeagueTeamResponse")
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void createLeagueTeam_seasonMissing_returnsSeasonNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateTeamRequestConverter();
        when(leagueTeamService.createTeam(any(CreateLeagueTeamRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new SeasonNotFoundException(SEASON_ID));

        graphQlTester
                .document("""
                        mutation { createLeagueTeam(input: { seasonId: "10", name: "Reds" }) {
                          __typename
                          ... on SeasonNotFoundError { message seasonId }
                        } }
                        """)
                .execute()
                .path("createLeagueTeam.__typename")
                .entity(String.class)
                .isEqualTo("SeasonNotFoundError")
                .path("createLeagueTeam.seasonId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void updateLeagueTeam_versionMismatch_returnsStaleWriteError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubUpdateTeamRequestConverter(2L);
        when(leagueTeamService.updateTeam(any(UpdateLeagueTeamRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new StaleWriteException("LeagueTeam", TEAM_ID));

        graphQlTester
                .document("""
                        mutation { updateLeagueTeam(input: { teamId: "50", name: "New", expectedVersion: 2 }) {
                          __typename
                          ... on StaleWriteError { entityName entityId }
                        } }
                        """)
                .execute()
                .path("updateLeagueTeam.__typename")
                .entity(String.class)
                .isEqualTo("StaleWriteError")
                .path("updateLeagueTeam.entityId")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void setLeagueTeamCaptain_notRostered_returnsCaptainNotRosteredError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueTeamService.setCaptain(eq(TEAM_ID), eq(CAPTAIN_USER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new CaptainNotRosteredException(TEAM_ID, CAPTAIN_USER_ID));

        graphQlTester
                .document("""
                        mutation { setLeagueTeamCaptain(input: { teamId: "50", captainUserId: "500" }) {
                          __typename
                          ... on CaptainNotRosteredError { teamId userId }
                        } }
                        """)
                .execute()
                .path("setLeagueTeamCaptain.__typename")
                .entity(String.class)
                .isEqualTo("CaptainNotRosteredError")
                .path("setLeagueTeamCaptain.teamId")
                .entity(String.class)
                .isEqualTo("50")
                .path("setLeagueTeamCaptain.userId")
                .entity(String.class)
                .isEqualTo("500");
    }

    @Test
    void deleteLeagueTeam_noGameRefs_returnsHardDeletedResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueTeamService.deleteTeam(eq(TEAM_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(new DeleteLeagueTeamResult.HardDeleted(TEAM_ID));

        graphQlTester
                .document("""
                        mutation { deleteLeagueTeam(teamId: "50") {
                          __typename
                          ... on HardDeletedLeagueTeamResponse { id }
                        } }
                        """)
                .execute()
                .path("deleteLeagueTeam.__typename")
                .entity(String.class)
                .isEqualTo("HardDeletedLeagueTeamResponse");
    }

    @Test
    void deleteLeagueTeam_withGameRefs_returnsArchivedResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubTeamConverter();
        LeagueTeam archived = buildTeam(TEAM_ID, SEASON_ID, "Archived");
        archived.setArchivedAt(Instant.parse("2026-01-01T00:00:00Z"));
        when(leagueTeamService.deleteTeam(eq(TEAM_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(new DeleteLeagueTeamResult.Archived(archived));

        graphQlTester
                .document("""
                        mutation { deleteLeagueTeam(teamId: "50") {
                          __typename
                          ... on ArchivedLeagueTeamResponse { team { id archivedAt } }
                        } }
                        """)
                .execute()
                .path("deleteLeagueTeam.__typename")
                .entity(String.class)
                .isEqualTo("ArchivedLeagueTeamResponse")
                .path("deleteLeagueTeam.team.archivedAt")
                .entity(String.class)
                .isEqualTo("2026-01-01T00:00:00Z");
    }

    @Test
    void copyTeamsFromPreviousSeason_dryRun_returnsPlannedCopyResponseWithRosterPlayerIds() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCopyRequestConverter(true, true);
        when(leagueTeamService.copyTeamsFromPreviousSeason(any(CopyTeamsRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(new CopyTeamsResult.Planned(List.of(
                        new CopyTeamsResult.Preview(TEAM_ID, "Reds", "red", CAPTAIN_USER_ID, List.of(1L, 2L)))));

        graphQlTester
                .document("""
                        mutation { copyTeamsFromPreviousSeason(input: {
                          sourceSeasonId: "12", targetSeasonId: "10", dryRun: true, carryCaptains: true
                        }) {
                          __typename
                          ... on PlannedCopyResponse {
                            previews { sourceTeamId name captainUserId rosterPlayerIds }
                          }
                        } }
                        """)
                .execute()
                .path("copyTeamsFromPreviousSeason.__typename")
                .entity(String.class)
                .isEqualTo("PlannedCopyResponse")
                .path("copyTeamsFromPreviousSeason.previews[0].rosterPlayerIds")
                .entityList(String.class)
                .containsExactly("1", "2");
    }

    @Test
    void copyTeamsFromPreviousSeason_applied_returnsAppliedCopyResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCopyRequestConverter(false, true);
        stubTeamConverter();
        when(leagueTeamService.copyTeamsFromPreviousSeason(any(CopyTeamsRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(new CopyTeamsResult.Applied(List.of(buildTeam(TEAM_ID, SEASON_ID, "Reds"))));

        graphQlTester
                .document("""
                        mutation { copyTeamsFromPreviousSeason(input: {
                          sourceSeasonId: "12", targetSeasonId: "10", dryRun: false
                        }) {
                          __typename
                          ... on AppliedCopyResponse { createdTeams { id name } }
                        } }
                        """)
                .execute()
                .path("copyTeamsFromPreviousSeason.__typename")
                .entity(String.class)
                .isEqualTo("AppliedCopyResponse")
                .path("copyTeamsFromPreviousSeason.createdTeams[0].id")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void copyTeamsFromPreviousSeason_crossLeague_returnsCrossLeaguePlayerError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCopyRequestConverter(false, true);
        when(leagueTeamService.copyTeamsFromPreviousSeason(any(CopyTeamsRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new CrossLeaguePlayerException(null, LEAGUE_ID));

        graphQlTester
                .document("""
                        mutation { copyTeamsFromPreviousSeason(input: {
                          sourceSeasonId: "12", targetSeasonId: "10"
                        }) {
                          __typename
                          ... on CrossLeaguePlayerError { leagueId playerId }
                        } }
                        """)
                .execute()
                .path("copyTeamsFromPreviousSeason.__typename")
                .entity(String.class)
                .isEqualTo("CrossLeaguePlayerError")
                .path("copyTeamsFromPreviousSeason.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    // ============================================================================
    // Archived league: the exception's league id is echoed, never an input id
    // ============================================================================

    @Test
    void createLeagueTeam_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateTeamRequestConverter();
        when(leagueTeamService.createTeam(any(CreateLeagueTeamRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived("createLeagueTeam(input: { seasonId: \"10\", name: \"Reds\" })", "createLeagueTeam");
    }

    @Test
    void updateLeagueTeam_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubUpdateTeamRequestConverter(null);
        when(leagueTeamService.updateTeam(any(UpdateLeagueTeamRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived("updateLeagueTeam(input: { teamId: \"50\", name: \"New\" })", "updateLeagueTeam");
    }

    @Test
    void setLeagueTeamCaptain_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueTeamService.setCaptain(eq(TEAM_ID), eq(CAPTAIN_USER_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "setLeagueTeamCaptain(input: { teamId: \"50\", captainUserId: \"500\" })", "setLeagueTeamCaptain");
    }

    @Test
    void deleteLeagueTeam_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueTeamService.deleteTeam(eq(TEAM_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived("deleteLeagueTeam(teamId: \"50\")", "deleteLeagueTeam");
    }

    @Test
    void copyTeamsFromPreviousSeason_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCopyRequestConverter(true, true);
        when(leagueTeamService.copyTeamsFromPreviousSeason(any(CopyTeamsRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        assertLeagueArchived(
                "copyTeamsFromPreviousSeason(input: { sourceSeasonId: \"12\", targetSeasonId: \"10\", dryRun: true })",
                "copyTeamsFromPreviousSeason");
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
