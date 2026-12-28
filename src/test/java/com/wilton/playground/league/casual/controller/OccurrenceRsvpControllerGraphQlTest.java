package com.wilton.playground.league.casual.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.controller.converter.GameSeriesToGameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.OccurrenceRsvpToOccurrenceRsvpGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.OccurrenceRsvpGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpRequest;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpResult;
import com.wilton.playground.league.casual.service.dto.WithdrawalResult;
import com.wilton.playground.league.exception.GameNotScheduledException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.OccurrenceAlreadyStartedException;
import com.wilton.playground.league.exception.OccurrenceNotMaterializedException;
import com.wilton.playground.league.exception.OccurrenceRsvpNotFoundException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({OccurrenceRsvpController.class, GameSeriesController.class, GroupController.class})
@Import({GameMetadataResponseFactory.class, RruleValidator.class})
class OccurrenceRsvpControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final Long OTHER_USER_ID = 8L;
    private static final LocalDate DATE = LocalDate.of(2026, 5, 18);
    private static final Instant START = Instant.parse("2026-05-18T22:00:00Z");

    @MockitoBean
    private OccurrenceRsvpService occurrenceRsvpService;

    @MockitoBean
    private GameSeriesService gameSeriesService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private Venues venues;

    @MockitoBean
    private GroupMembershipService groupMembershipService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(conversionService.convert(any(OccurrenceRsvp.class), eq(OccurrenceRsvpGraphQLDto.class)))
                .thenAnswer(inv -> new OccurrenceRsvpToOccurrenceRsvpGraphQLDto().convert(inv.getArgument(0)));
        when(conversionService.convert(any(GameSeries.class), eq(GameSeriesGraphQLDto.class)))
                .thenAnswer(inv -> new GameSeriesToGameSeriesGraphQLDto().convert(inv.getArgument(0)));
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.TENNIS);
        series.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        series.setMaxParticipants(2);
        series.setStatus(GameSeriesStatus.ACTIVE);
        return series;
    }

    private OccurrenceRsvp rsvp(Long id, Long userId, RsvpStatus status, RsvpSource source, String guestName) {
        OccurrenceRsvp rsvp = new OccurrenceRsvp();
        rsvp.setId(id);
        rsvp.setSeriesId(SERIES_ID);
        rsvp.setLocalOccurrenceDate(DATE);
        rsvp.setUserId(userId);
        rsvp.setSource(source);
        rsvp.setGuestName(guestName);
        rsvp.changeStatus(status, Instant.parse("2026-05-10T00:00:00Z"));
        return rsvp;
    }

    private void stubUser(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        when(playgroundUserService.getUsers(any(), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(user), ScrollPosition::offset, false));
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId(userId);
        when(conversionService.convert(any(PlaygroundUser.class), eq(UserGraphQLDto.class)))
                .thenReturn(dto);
    }

    private static final String UPSERT = """
            mutation {
              upsertOccurrenceRsvp(input: { seriesId: 300, occurrenceDate: "2026-05-18", answer: YES, guestName: "Alice" }) {
                __typename
                ... on UpsertOccurrenceRsvpResponse {
                  wasWaitlisted
                  rsvp { id status source guestName waitlistedAt localOccurrenceDate }
                }
                ... on Error { message }
                ... on OccurrenceAlreadyStartedError { startInstant }
                ... on OccurrenceSkippedError { occurrenceDate }
              }
            }
            """;

    @Nested
    class Upsert {

        @Test
        void happyPath_mapsAnswerAndGuest_returnsTheRow() {
            when(occurrenceRsvpService.upsertOccurrenceRsvp(any(), any()))
                    .thenReturn(new UpsertOccurrenceRsvpResult(
                            rsvp(1L, principal.id(), RsvpStatus.YES, RsvpSource.EXPLICIT, "Alice"), false));

            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertOccurrenceRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("UpsertOccurrenceRsvpResponse")
                    .path("upsertOccurrenceRsvp.wasWaitlisted")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("upsertOccurrenceRsvp.rsvp.status")
                    .entity(String.class)
                    .isEqualTo("YES")
                    .path("upsertOccurrenceRsvp.rsvp.guestName")
                    .entity(String.class)
                    .isEqualTo("Alice")
                    .path("upsertOccurrenceRsvp.rsvp.waitlistedAt")
                    .valueIsNull();

            ArgumentCaptor<UpsertOccurrenceRsvpRequest> request =
                    ArgumentCaptor.forClass(UpsertOccurrenceRsvpRequest.class);
            verify(occurrenceRsvpService).upsertOccurrenceRsvp(request.capture(), eq(principal));
            assertThat(request.getValue())
                    .isEqualTo(new UpsertOccurrenceRsvpRequest(SERIES_ID, DATE, RsvpStatus.YES, "Alice"));
        }

        @Test
        void waitlisted_surfacesFlagAndQueueTime() {
            when(occurrenceRsvpService.upsertOccurrenceRsvp(any(), any()))
                    .thenReturn(new UpsertOccurrenceRsvpResult(
                            rsvp(1L, principal.id(), RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, null), true));

            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertOccurrenceRsvp.wasWaitlisted")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("upsertOccurrenceRsvp.rsvp.status")
                    .entity(String.class)
                    .isEqualTo("WAITLIST")
                    .path("upsertOccurrenceRsvp.rsvp.waitlistedAt")
                    .entity(String.class)
                    .isEqualTo("2026-05-10T00:00:00Z");
        }

        private void assertTypename(RuntimeException thrown, String expected) {
            when(occurrenceRsvpService.upsertOccurrenceRsvp(any(), any())).thenThrow(thrown);
            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertOccurrenceRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo(expected);
        }

        @Test
        void notFound() {
            assertTypename(new GameSeriesNotFoundException(SERIES_ID), "GameSeriesNotFoundError");
        }

        @Test
        void ended() {
            assertTypename(new GameSeriesEndedException(SERIES_ID), "GameSeriesEndedError");
        }

        @Test
        void skipped() {
            assertTypename(new OccurrenceSkippedException(SERIES_ID, DATE), "OccurrenceSkippedError");
        }

        @Test
        void invalidDate() {
            assertTypename(new InvalidOccurrenceDateException(SERIES_ID, DATE), "InvalidOccurrenceDateError");
        }

        @Test
        void materialized() {
            assertTypename(
                    new OccurrenceAlreadyMaterializedException(SERIES_ID, DATE), "OccurrenceAlreadyMaterializedError");
        }

        @Test
        void started_carriesTheStartInstant() {
            when(occurrenceRsvpService.upsertOccurrenceRsvp(any(), any()))
                    .thenThrow(new OccurrenceAlreadyStartedException(SERIES_ID, DATE, START));

            graphQlTester
                    .document(UPSERT)
                    .execute()
                    .path("upsertOccurrenceRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("OccurrenceAlreadyStartedError")
                    .path("upsertOccurrenceRsvp.startInstant")
                    .entity(String.class)
                    .isEqualTo("2026-05-18T22:00:00Z");
        }
    }

    @Nested
    class Remove {

        private static final String REMOVE = """
                mutation {
                  removeOccurrenceRsvp(input: { seriesId: 300, occurrenceDate: "2026-05-18" }) {
                    __typename
                    ... on RemoveOccurrenceRsvpResponse { rsvp { status source } }
                  }
                }
                """;

        @Test
        void nonResponder_isNullRsvp() {
            when(occurrenceRsvpService.removeOccurrenceRsvp(eq(SERIES_ID), eq(DATE), any()))
                    .thenReturn(null);

            graphQlTester
                    .document(REMOVE)
                    .execute()
                    .path("removeOccurrenceRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveOccurrenceRsvpResponse")
                    .path("removeOccurrenceRsvp.rsvp")
                    .valueIsNull();
        }

        @Test
        void revertedToStanding_returnsTheDerivedRow() {
            when(occurrenceRsvpService.removeOccurrenceRsvp(eq(SERIES_ID), eq(DATE), any()))
                    .thenReturn(rsvp(1L, principal.id(), RsvpStatus.NO, RsvpSource.STANDING_DERIVED, null));

            graphQlTester
                    .document(REMOVE)
                    .execute()
                    .path("removeOccurrenceRsvp.rsvp.source")
                    .entity(String.class)
                    .isEqualTo("STANDING_DERIVED");
        }

        @Test
        void materialized_isAnError() {
            when(occurrenceRsvpService.removeOccurrenceRsvp(eq(SERIES_ID), eq(DATE), any()))
                    .thenThrow(new OccurrenceAlreadyMaterializedException(SERIES_ID, DATE));

            graphQlTester
                    .document(REMOVE)
                    .execute()
                    .path("removeOccurrenceRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("OccurrenceAlreadyMaterializedError");
        }
    }

    @Nested
    class Withdraw {

        private static final String WITHDRAW = """
                mutation {
                  withdrawFromOccurrence(input: { seriesId: 300, occurrenceDate: "2026-05-18" }) {
                    __typename
                    ... on WithdrawFromOccurrenceResponse { rsvp { status } promotedUser { id } }
                    ... on GameNotScheduledError { gameId status }
                  }
                }
                """;

        @Test
        void happyPath_resolvesThePromotedUser() {
            stubUser(OTHER_USER_ID);
            when(occurrenceRsvpService.withdrawFromOccurrence(eq(SERIES_ID), eq(DATE), any()))
                    .thenReturn(new WithdrawalResult(
                            rsvp(1L, principal.id(), RsvpStatus.NO, RsvpSource.EXPLICIT, null), OTHER_USER_ID));

            graphQlTester
                    .document(WITHDRAW)
                    .execute()
                    .path("withdrawFromOccurrence.rsvp.status")
                    .entity(String.class)
                    .isEqualTo("NO")
                    .path("withdrawFromOccurrence.promotedUser.id")
                    .entity(String.class)
                    .isEqualTo("8");
        }

        @Test
        void nobodyPromoted_isNullUser() {
            when(occurrenceRsvpService.withdrawFromOccurrence(eq(SERIES_ID), eq(DATE), any()))
                    .thenReturn(new WithdrawalResult(
                            rsvp(1L, principal.id(), RsvpStatus.NO, RsvpSource.EXPLICIT, null), null));

            graphQlTester
                    .document(WITHDRAW)
                    .execute()
                    .path("withdrawFromOccurrence.promotedUser")
                    .valueIsNull();
        }

        private void assertTypename(RuntimeException thrown, String expected) {
            when(occurrenceRsvpService.withdrawFromOccurrence(eq(SERIES_ID), eq(DATE), any()))
                    .thenThrow(thrown);
            graphQlTester
                    .document(WITHDRAW)
                    .execute()
                    .path("withdrawFromOccurrence.__typename")
                    .entity(String.class)
                    .isEqualTo(expected);
        }

        @Test
        void notFound() {
            assertTypename(new GameSeriesNotFoundException(SERIES_ID), "GameSeriesNotFoundError");
        }

        @Test
        void notMaterialized() {
            assertTypename(new OccurrenceNotMaterializedException(SERIES_ID, DATE), "OccurrenceNotMaterializedError");
        }

        @Test
        void started() {
            assertTypename(
                    new OccurrenceAlreadyStartedException(SERIES_ID, DATE, START), "OccurrenceAlreadyStartedError");
        }

        @Test
        void noRow() {
            assertTypename(new OccurrenceRsvpNotFoundException(SERIES_ID, DATE), "OccurrenceRsvpNotFoundError");
        }

        @Test
        void withdrawFromOccurrence_groupArchived_returnsGroupArchivedError() {
            when(occurrenceRsvpService.withdrawFromOccurrence(eq(SERIES_ID), eq(DATE), any()))
                    .thenThrow(new GroupArchivedException(99L));

            graphQlTester
                    .document("""
                            mutation {
                              withdrawFromOccurrence(input: { seriesId: 300, occurrenceDate: "2026-05-18" }) {
                                __typename
                                ... on GroupArchivedError { groupId }
                              }
                            }
                            """)
                    .execute()
                    .path("withdrawFromOccurrence.__typename")
                    .entity(String.class)
                    .isEqualTo("GroupArchivedError")
                    .path("withdrawFromOccurrence.groupId")
                    .entity(String.class)
                    .isEqualTo("99");
        }

        @Test
        void gameNotScheduled_carriesGameAndStatus() {
            when(occurrenceRsvpService.withdrawFromOccurrence(eq(SERIES_ID), eq(DATE), any()))
                    .thenThrow(new GameNotScheduledException(900L, GameStatus.CANCELLED));

            graphQlTester
                    .document(WITHDRAW)
                    .execute()
                    .path("withdrawFromOccurrence.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotScheduledError")
                    .path("withdrawFromOccurrence.gameId")
                    .entity(String.class)
                    .isEqualTo("900")
                    .path("withdrawFromOccurrence.status")
                    .entity(String.class)
                    .isEqualTo("CANCELLED");
        }
    }

    @Nested
    class OccurrenceFields {

        private static final LocalDate NEXT = LocalDate.of(2026, 5, 25);

        @BeforeEach
        void stubGroupAndOccurrences() {
            Group group = new Group();
            group.setId(GROUP_ID);
            GroupGraphQLDto groupDto = new GroupGraphQLDto();
            groupDto.setId(GROUP_ID);
            groupDto.setSlug("tennis");
            groupDto.setName("Tennis");
            groupDto.setVisibility(GroupVisibility.UNLISTED);
            groupDto.setStatus(GroupStatus.ACTIVE);
            groupDto.setTimezone("America/New_York");
            when(groupService.resolveByIdOrSlug(eq("99"), any())).thenReturn(Optional.of(group));
            when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                    .thenReturn(groupDto);
            when(gameSeriesService.findForGroup(eq(GROUP_ID), any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(series()), ScrollPosition::offset, false));
            when(gameSeriesService.upcomingOccurrences(eq(SERIES_ID), eq(DATE), eq(NEXT), any()))
                    .thenReturn(List.of(
                            new GameSeriesOccurrence(series(), DATE, START, false, null),
                            new GameSeriesOccurrence(series(), NEXT, START.plusSeconds(7 * 86400), false, null)));
            when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of());
        }

        private static final String OCCURRENCES = """
                query {
                  group(idOrSlug: "99") {
                    gameSeries(first: 10) {
                      edges { node {
                        upcomingOccurrences(from: "2026-05-18", to: "2026-05-25") {
                          localOccurrenceDate
                          rsvps { id status guestName series { id } }
                          myRsvp { id status }
                        }
                      } }
                    }
                  }
                }
                """;

        @Test
        void rsvpsAndMyRsvp_areBatchedPerOccurrence() {
            Set<SeriesDate> keys = Set.of(new SeriesDate(SERIES_ID, DATE), new SeriesDate(SERIES_ID, NEXT));
            OccurrenceRsvp mine = rsvp(1L, principal.id(), RsvpStatus.YES, RsvpSource.EXPLICIT, "Alice");
            OccurrenceRsvp other = rsvp(2L, OTHER_USER_ID, RsvpStatus.WAITLIST, RsvpSource.STANDING_DERIVED, null);
            when(occurrenceRsvpService.findForOccurrences(keys))
                    .thenReturn(Map.of(
                            new SeriesDate(SERIES_ID, DATE), List.of(mine, other),
                            new SeriesDate(SERIES_ID, NEXT), List.of()));
            when(occurrenceRsvpService.findMineForOccurrences(eq(keys), any()))
                    .thenReturn(Map.of(new SeriesDate(SERIES_ID, DATE), mine));
            when(gameSeriesService.findReadableByIds(eq(Set.of(SERIES_ID)), any()))
                    .thenReturn(Map.of(SERIES_ID, series()));

            graphQlTester
                    .document(OCCURRENCES)
                    .execute()
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].rsvps[0].id")
                    .entity(String.class)
                    .isEqualTo("1")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].rsvps[0].guestName")
                    .entity(String.class)
                    .isEqualTo("Alice")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].rsvps[1].status")
                    .entity(String.class)
                    .isEqualTo("WAITLIST")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].rsvps[0].series.id")
                    .entity(String.class)
                    .isEqualTo("300")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].myRsvp.id")
                    .entity(String.class)
                    .isEqualTo("1")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[1].rsvps")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[1].myRsvp")
                    .valueIsNull();
        }
    }
}
