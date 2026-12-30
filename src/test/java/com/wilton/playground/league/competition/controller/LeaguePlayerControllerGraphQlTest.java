package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeaguePlayerController.class)
class LeaguePlayerControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long TEAM_ID = 50L;
    private static final Long MEMBER_ID = 300L;
    private static final Long OTHER_MEMBER_ID = 301L;
    private static final String ADD = "addLeaguePlayerToTeam(input: { teamId: \"50\", memberId: \"300\" })";
    private static final String REMOVE = "removeLeaguePlayerFromTeam(input: { teamId: \"50\", memberId: \"300\" })";
    private static final String SWAP =
            "swapLeagueTeamPlayer(input: { teamId: \"50\", fromMemberId: \"300\", toMemberId: \"301\" })";

    @MockitoBean
    private LeaguePlayerService leaguePlayerService;

    @MockitoBean
    private LeagueTeamService leagueTeamService;

    @MockitoBean
    private LeagueService leagueService;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private PersonDisplay personDisplay;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void setUp() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(conversionService.convert(any(LeagueTeamRoster.class), eq(LeagueTeamRosterGraphQLDto.class)))
                .thenAnswer(inv -> {
                    LeagueTeamRoster place = inv.getArgument(0);
                    LeagueTeamRosterGraphQLDto dto = new LeagueTeamRosterGraphQLDto();
                    dto.setId(place.getId());
                    dto.setTeamId(place.getTeamId());
                    dto.setAddedAt(place.getAddedAt());
                    dto.setRemovedAt(place.getRemovedAt());
                    return dto;
                });
    }

    @Test
    void adding_answersWithThePlace() {
        when(leaguePlayerService.addPlayerToTeam(eq(TEAM_ID), eq(MEMBER_ID), any()))
                .thenReturn(place(999L));

        run(ADD, "... on AddLeaguePlayerToTeamResponse { rosterEntry { id } }", "rosterEntry.id", "999");
    }

    @Test
    void removing_answersWithThePlace() {
        when(leaguePlayerService.removePlayerFromTeam(eq(TEAM_ID), eq(MEMBER_ID), any()))
                .thenReturn(place(999L));

        run(REMOVE, "... on RemoveLeaguePlayerFromTeamResponse { rosterEntry { id } }", "rosterEntry.id", "999");
    }

    @Test
    void swapping_answersWithBothPlaces() {
        when(leaguePlayerService.swapTeamPlayer(eq(TEAM_ID), eq(MEMBER_ID), eq(OTHER_MEMBER_ID), any()))
                .thenReturn(new SwapLeagueTeamPlayerResult(place(888L), place(889L)));

        String selection = "... on SwapLeagueTeamPlayerResponse { removedEntry { id } addedEntry { id } }";
        run(SWAP, selection, "removedEntry.id", "888");
        run(SWAP, selection, "addedEntry.id", "889");
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
                Arguments.of(new LeagueTeamNotFoundException(TEAM_ID), "LeagueTeamNotFoundError", "teamId", "50"),
                Arguments.of(new LeaguePlayerNotFoundException(301L), "LeaguePlayerNotFoundError", "memberId", "301"),
                Arguments.of(new LeagueArchivedException(100L), "LeagueArchivedError", "leagueId", "100"),
                Arguments.of(
                        new InsufficientLeagueRoleException(100L, "LEAGUE_ADMIN"),
                        "InsufficientLeagueRoleError",
                        "leagueId",
                        "100"),
                Arguments.of(new ArchivedLeagueTeamException(TEAM_ID), "ArchivedLeagueTeamError", "teamId", "50"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("refusals")
    void eachRefusal_isAnsweredByEachOfThem(RuntimeException refusal, String type, String field, String value) {
        when(leaguePlayerService.addPlayerToTeam(any(), any(), any())).thenThrow(refusal);
        when(leaguePlayerService.removePlayerFromTeam(any(), any(), any())).thenThrow(refusal);
        when(leaguePlayerService.swapTeamPlayer(any(), any(), any(), any())).thenThrow(refusal);

        for (String call : List.of(ADD, REMOVE, SWAP)) {
            run(call, "... on %s { %s }".formatted(type, field), field, value);
        }
    }

    private void run(String call, String selection, String field, String value) {
        String mutation = call.substring(0, call.indexOf('('));
        assertThat(graphQlTester
                        .document("mutation { " + call + " { " + selection + " } }")
                        .execute()
                        .path(mutation + "." + field)
                        .entity(String.class)
                        .get())
                .isEqualTo(value);
    }

    private static LeagueTeamRoster place(Long id) {
        LeagueTeamRoster place = new LeagueTeamRoster();
        place.setId(id);
        place.setTeamId(TEAM_ID);
        place.setAddedAt(Instant.parse("2026-04-01T00:00:00Z"));
        return place;
    }
}
