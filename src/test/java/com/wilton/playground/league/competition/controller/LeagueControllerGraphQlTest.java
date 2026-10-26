package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Controller-level coverage for {@code createLeague}'s gameDefaults validation errors ({@code
 * GameDefaultsRequiredError} / {@code GameDefaultsSportMismatchError}) and for {@code
 * addLeagueMember}'s authorization denial mapping to {@code InsufficientLeagueRoleError}.
 */
@GraphQlTest(LeagueController.class)
class LeagueControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long ORG_ID = 42L;

    @MockitoBean
    private LeagueService leagueService;

    @MockitoBean
    private LeagueMembershipService leagueMembershipService;

    @MockitoBean
    private OrganizationService organizationService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameMetadataResponseFactory gameMetadataResponseFactory;

    private void stubCreateRequestConverter(SportType sportType) {
        when(conversionService.convert(any(), eq(CreateLeagueRequest.class)))
                .thenAnswer(a -> new CreateLeagueRequest(
                        ORG_ID, "My League", sportType, null, null, null, "America/New_York", null, null));
    }

    @Test
    void createLeague_schedulableSportWithoutDefaults_returnsGameDefaultsRequiredError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter(SportType.BASKETBALL);
        when(leagueService.createLeague(any(CreateLeagueRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameDefaultsRequiredException(SportType.BASKETBALL, GameDefaults.SUPPORTED_SPORTS));

        graphQlTester
                .document("""
                        mutation {
                          createLeague(input: {
                            organizationId: "42", name: "My League",
                            sportType: BASKETBALL, timezone: "America/New_York"
                          }) {
                            __typename
                            ... on GameDefaultsRequiredError { message sportType supportedSports }
                          }
                        }
                        """)
                .execute()
                .path("createLeague.__typename")
                .entity(String.class)
                .isEqualTo("GameDefaultsRequiredError")
                .path("createLeague.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("createLeague.supportedSports")
                .entityList(String.class)
                .contains("BASKETBALL");
    }

    @Test
    void createLeague_mismatchedDefaultsBranch_returnsGameDefaultsSportMismatchError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter(SportType.BASKETBALL);
        when(leagueService.createLeague(any(CreateLeagueRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameDefaultsSportMismatchException(SportType.BASKETBALL, SportType.TENNIS));

        graphQlTester
                .document("""
                        mutation {
                          createLeague(input: {
                            organizationId: "42", name: "My League",
                            sportType: BASKETBALL, timezone: "America/New_York"
                          }) {
                            __typename
                            ... on GameDefaultsSportMismatchError { message expectedSport providedSport }
                          }
                        }
                        """)
                .execute()
                .path("createLeague.__typename")
                .entity(String.class)
                .isEqualTo("GameDefaultsSportMismatchError")
                .path("createLeague.expectedSport")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("createLeague.providedSport")
                .entity(String.class)
                .isEqualTo("TENNIS");
    }

    @Test
    void viewerIsAdmin_derivedFromAdministrableLeagueIds_notFromMembership() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(7L);
        when(leagueService.resolveByIdOrSlug(eq("7"), any(PlaygroundPrincipal.class)))
                .thenReturn(Optional.of(new League()));
        when(conversionService.convert(any(League.class), eq(LeagueGraphQLDto.class)))
                .thenReturn(dto);
        when(leagueService.administrableLeagueIds(eq(Set.of(7L)), any(PlaygroundPrincipal.class)))
                .thenReturn(Set.of(7L));

        graphQlTester
                .document("""
                        query { league(idOrSlug: "7") { id viewerIsAdmin } }
                        """)
                .execute()
                .path("league.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void addLeagueMember_nonAdmin_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueMembershipService.addMember(any(), any(), any(LeagueRole.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new AccessDeniedException("not a league admin"));

        graphQlTester
                .document("""
                        mutation {
                          addLeagueMember(input: {
                            leagueId: "100", recipient: { userId: "500" }
                          }) {
                            __typename
                            ... on InsufficientLeagueRoleError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("addLeagueMember.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }
}
