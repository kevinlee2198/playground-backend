package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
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
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeagueController.class)
class LeagueControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long ORG_ID = 42L;

    private static final String ARCHIVE_PREVIEW_QUERY = """
            query { league(idOrSlug: "7") { id archivePreview {
              gamesToCancelCount unconfirmedResultCount unreportedPastGameCount activeSeasonCount
            } } }
            """;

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
                        ORG_ID, "My League", sportType, null, null, null, "America/New_York", null));
    }

    @Test
    void createLeague_withoutGameDefaults_isValidationError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter(SportType.BASKETBALL);

        graphQlTester
                .document("""
                        mutation {
                          createLeague(input: {
                            organizationId: "42", name: "My League",
                            sportType: BASKETBALL, timezone: "America/New_York"
                          }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getMessage()).contains("gameDefaults")));

        verifyNoInteractions(leagueService);
    }

    @Test
    void createLeague_gameDefaultsWithoutAFormat_isValidationError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document("""
                        mutation {
                          createLeague(input: {
                            organizationId: "42", name: "My League",
                            sportType: TENNIS, timezone: "America/New_York",
                            gameDefaults: { tennis: {} }
                          }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getMessage()).contains("format")));

        verifyNoInteractions(leagueService);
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
                            sportType: BASKETBALL, timezone: "America/New_York",
                            gameDefaults: { tennis: { format: SINGLES } }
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
    void createLeague_archivedOrg_returnsOrganizationArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter(SportType.BASKETBALL);
        when(leagueService.createLeague(any(CreateLeagueRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new OrganizationArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          createLeague(input: {
                            organizationId: "5", name: "My League",
                            sportType: BASKETBALL, timezone: "America/New_York",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            __typename
                            ... on OrganizationArchivedError { message organizationId }
                          }
                        }
                        """)
                .execute()
                .path("createLeague.__typename")
                .entity(String.class)
                .isEqualTo("OrganizationArchivedError")
                .path("createLeague.organizationId")
                .entity(String.class)
                .isEqualTo("5")
                .path("createLeague.message")
                .entity(String.class)
                .isEqualTo("Organization 7 is archived");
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
    void archivePreview_mapsTheCounts() {
        stubLeague7();
        when(leagueService.archivePreviews(eq(Set.of(7L)), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of(7L, new LeagueArchivePreview(1, 2, 3, 4)));

        graphQlTester
                .document(ARCHIVE_PREVIEW_QUERY)
                .execute()
                .path("league.archivePreview.gamesToCancelCount")
                .entity(Integer.class)
                .isEqualTo(1)
                .path("league.archivePreview.unconfirmedResultCount")
                .entity(Integer.class)
                .isEqualTo(2)
                .path("league.archivePreview.unreportedPastGameCount")
                .entity(Integer.class)
                .isEqualTo(3)
                .path("league.archivePreview.activeSeasonCount")
                .entity(Integer.class)
                .isEqualTo(4);
    }

    @Test
    void archivePreview_nullWhenTheServiceOmitsTheLeague() {
        stubLeague7();
        when(leagueService.archivePreviews(eq(Set.of(7L)), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of());

        graphQlTester
                .document(ARCHIVE_PREVIEW_QUERY)
                .execute()
                .path("league.id")
                .entity(String.class)
                .isEqualTo("7")
                .path("league.archivePreview")
                .valueIsNull();
    }

    private void stubLeague7() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(7L);
        when(leagueService.resolveByIdOrSlug(eq("7"), any(PlaygroundPrincipal.class)))
                .thenReturn(Optional.of(new League()));
        when(conversionService.convert(any(League.class), eq(LeagueGraphQLDto.class)))
                .thenReturn(dto);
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

    @Test
    void addLeagueMember_archived_returnsLeagueArchivedError_echoingInputId() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueMembershipService.addMember(any(), any(), any(LeagueRole.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          addLeagueMember(input: {
                            leagueId: "100", recipient: { userId: "500" }
                          }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("addLeagueMember.leagueId")
                .entity(String.class)
                .isEqualTo("100")
                .path("addLeagueMember.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    @Test
    void archiveLeague_returnsCancelledGameCount() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        League league = new League();
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(10L);
        when(leagueService.archiveLeague(eq(10L), any(PlaygroundPrincipal.class)))
                .thenReturn(new ArchivedLeague(league, 2));
        when(conversionService.convert(league, LeagueGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          archiveLeague(leagueId: "10") {
                            __typename
                            ... on ArchiveLeagueResponse { league { id } cancelledGameCount }
                          }
                        }
                        """)
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse")
                .path("archiveLeague.league.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("archiveLeague.cancelledGameCount")
                .entity(Integer.class)
                .isEqualTo(2);
    }

    @Test
    void updateLeague_archived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(leagueService.updateLeague(any(), any())).thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          updateLeague(input: { leagueId: "10", name: "Renamed" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo("10")
                .path("updateLeague.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }
}
