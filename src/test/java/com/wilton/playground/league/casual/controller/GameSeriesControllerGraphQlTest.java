package com.wilton.playground.league.casual.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.api.geo.converter.PlaceDetailsToPlaceGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.controller.converter.CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest;
import com.wilton.playground.league.casual.controller.converter.GameSeriesToGameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.rrule.RecurrenceField;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.DayOfWeek;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameSeriesController.class, GroupController.class})
@Import({GameMetadataResponseFactory.class, RruleValidator.class})
class GameSeriesControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;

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
        when(conversionService.convert(any(GameSeries.class), eq(GameSeriesGraphQLDto.class)))
                .thenAnswer(inv -> new GameSeriesToGameSeriesGraphQLDto().convert(inv.getArgument(0)));
        when(venues.detailsOf(any()))
                .thenReturn(Map.of(series().getPlace(), new PlaceDetails(null, "Rec Center", null, null, "Court 3")));
        when(conversionService.convert(any(PlaceDetails.class), eq(PlaceGraphQLDto.class)))
                .thenAnswer(inv -> new PlaceDetailsToPlaceGraphQLDto().convert(inv.getArgument(0)));
        when(conversionService.convert(any(CreateGameSeriesInputGraphQLDto.class), eq(CreateGameSeriesRequest.class)))
                .thenAnswer(inv ->
                        new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest().convert(inv.getArgument(0)));
        when(conversionService.convert(any(UpdateGameSeriesInputGraphQLDto.class), eq(UpdateGameSeriesRequest.class)))
                .thenAnswer(inv ->
                        new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest().convert(inv.getArgument(0)));
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setName("Tuesday Run");
        series.setRrule("FREQ=WEEKLY;BYDAY=TU");
        series.setDtstart(LocalDateTime.parse("2026-04-21T19:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        series.setPlace(new Place("Rec Center", null, null, "Court 3"));
        series.setStatus(GameSeriesStatus.ACTIVE);
        return series;
    }

    private static final String CREATE = """
            mutation {
              createGameSeries(input: {
                groupId: 99, name: "Tuesday Run", recurrence: { byDay: [TUESDAY] },
                dtstart: "2026-04-21T19:00", durationMinutes: 90,
                place: { own: { name: "Rec Center" } }, court: "Court 3",
                gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
              }) {
                __typename
                ... on CreateGameSeriesResponse {
                  series {
                    id rrule durationMinutes status skipDates court
                    place { name }
                    gameDefaults { __typename ... on BasketballGameMetadata { format periods } }
                  }
                }
                ... on Error { message }
                ... on GroupNotFoundError { notFoundGroupId: groupId }
                ... on InsufficientGroupRoleError { groupId }
                ... on GroupArchivedError { groupId }
                ... on RecurrenceInvalidError { field code }
              }
            }
            """;

    @ParameterizedTest
    @CsvSource({
        "'createGameSeries(input: { groupId: 99, recurrence: {}, dtstart: \"2026-04-21T19:00\", durationMinutes: 90,"
                + " gameDefaults: { basketball: { format: FIVE_ON_FIVE } }'",
        "'updateGameSeries(input: { seriesId: 300'"
    })
    void aPointThatIsNotOnTheEarth_isABadRequest(String call) {
        when(gameSeriesService.createGameSeries(any(), any())).thenReturn(series());
        when(gameSeriesService.updateGameSeries(any(), any())).thenReturn(series());
        String mutation = "mutation { " + call + ", place: { own: { address: { city: \"Test City\", country: \"US\" },"
                + " coordinates: { latitude: %s, longitude: 180 } } } }) { __typename } }";

        assertBadRequest(mutation.formatted("90.1"));
        graphQlTester.document(mutation.formatted("90")).execute().errors().verify();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "createGameSeries(input: { groupId: 99, recurrence: {}, dtstart: \"2026-04-21T19:00\","
                        + " durationMinutes: 90, gameDefaults: { basketball: { format: FIVE_ON_FIVE } }",
                "updateGameSeries(input: { seriesId: 300"
            })
    void aCourtIsAtMost50Characters(String call) {
        when(gameSeriesService.createGameSeries(any(), any())).thenReturn(series());
        when(gameSeriesService.updateGameSeries(any(), any())).thenReturn(series());
        String mutation =
                "mutation { " + call + ", place: { own: { name: \"Rec Center\" } }, court: \"%s\" }) { __typename } }";

        assertBadRequest(mutation.formatted("a".repeat(51)));
        graphQlTester
                .document(mutation.formatted("a".repeat(50)))
                .execute()
                .errors()
                .verify();
    }

    @Test
    void aNewSeriesWithACourtButNoPlace_isABadRequest() {
        assertBadRequest(CREATE.replace("place: { own: { name: \"Rec Center\" } }, ", ""));
    }

    private void assertBadRequest(String mutation) {
        graphQlTester
                .document(mutation)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(ResponseError::getErrorType)
                        .containsExactly(ErrorType.BAD_REQUEST));
    }

    @Nested
    class CreateGameSeries {

        @Test
        void happyPath_returnsSeriesWithDefaultsAndPlace() {
            when(gameSeriesService.createGameSeries(any(), any())).thenReturn(series());

            graphQlTester
                    .document(CREATE)
                    .execute()
                    .path("createGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateGameSeriesResponse")
                    .path("createGameSeries.series.id")
                    .entity(String.class)
                    .isEqualTo("300")
                    .path("createGameSeries.series.gameDefaults.__typename")
                    .entity(String.class)
                    .isEqualTo("BasketballGameMetadata")
                    .path("createGameSeries.series.gameDefaults.periods")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("createGameSeries.series.place.name")
                    .entity(String.class)
                    .isEqualTo("Rec Center")
                    .path("createGameSeries.series.court")
                    .entity(String.class)
                    .isEqualTo("Court 3")
                    .path("createGameSeries.series.status")
                    .entity(String.class)
                    .isEqualTo("ACTIVE");
        }

        private void assertTypename(RuntimeException thrown, String expectedTypename) {
            when(gameSeriesService.createGameSeries(any(), any())).thenThrow(thrown);
            graphQlTester
                    .document(CREATE)
                    .execute()
                    .path("createGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo(expectedTypename);
        }

        @Test
        void groupNotFound() {
            assertTypename(new GroupNotFoundException(GROUP_ID), "GroupNotFoundError");
        }

        @Test
        void insufficientRole() {
            assertTypename(new InsufficientGroupRoleException(GROUP_ID, "GROUP_ADMIN"), "InsufficientGroupRoleError");
        }

        @Test
        void groupArchived() {
            assertTypename(new GroupArchivedException(GROUP_ID), "GroupArchivedError");
        }

        @Test
        void createGameSeries_recurrenceInvalid_mapsTypedError() {
            when(gameSeriesService.createGameSeries(any(), any()))
                    .thenThrow(new RecurrenceInvalidException(
                            RecurrenceField.COUNT, RecurrenceInvalidException.OUT_OF_RANGE));

            graphQlTester
                    .document(CREATE)
                    .execute()
                    .path("createGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("RecurrenceInvalidError")
                    .path("createGameSeries.message")
                    .entity(String.class)
                    .isEqualTo("Occurrence count must be between 1 and 260.")
                    .path("createGameSeries.field")
                    .entity(String.class)
                    .isEqualTo("COUNT")
                    .path("createGameSeries.code")
                    .entity(String.class)
                    .isEqualTo("OUT_OF_RANGE");
        }

        @Test
        void createGameSeries_mapsStructuredRecurrenceToRequest() {
            when(gameSeriesService.createGameSeries(any(), any())).thenReturn(series());

            graphQlTester
                    .document(CREATE)
                    .execute()
                    .path("createGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateGameSeriesResponse");

            ArgumentCaptor<CreateGameSeriesRequest> request = ArgumentCaptor.forClass(CreateGameSeriesRequest.class);
            verify(gameSeriesService).createGameSeries(request.capture(), any());
            assertThat(request.getValue().recurrence())
                    .isEqualTo(new WeeklyRecurrence(1, Set.of(DayOfWeek.TUESDAY), null, null));
            assertThat(request.getValue().dtstart()).isEqualTo(LocalDateTime.parse("2026-04-21T19:00"));
            assertThat(request.getValue().gameDefaults())
                    .isEqualTo(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        }
    }

    @Nested
    class UpdateEndAndSkipDates {

        private static final String UPDATE = """
                mutation {
                  updateGameSeries(input: { seriesId: 300, expectedVersion: 2, name: "Renamed" }) {
                    __typename
                    ... on UpdateGameSeriesResponse { series { id name } }
                    ... on StaleWriteError { entityName entityId }
                    ... on GameSeriesNotFoundError { seriesId }
                    ... on GameSeriesEndedError { seriesId }
                  }
                }
                """;

        @Test
        void update_happyPath() {
            GameSeries renamed = series();
            renamed.setName("Renamed");
            when(gameSeriesService.updateGameSeries(any(), any())).thenReturn(renamed);

            graphQlTester
                    .document(UPDATE)
                    .execute()
                    .path("updateGameSeries.series.name")
                    .entity(String.class)
                    .isEqualTo("Renamed");
        }

        @Test
        void update_staleWrite() {
            when(gameSeriesService.updateGameSeries(any(), any()))
                    .thenThrow(new StaleWriteException("GameSeries", SERIES_ID));

            graphQlTester
                    .document(UPDATE)
                    .execute()
                    .path("updateGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("StaleWriteError")
                    .path("updateGameSeries.entityName")
                    .entity(String.class)
                    .isEqualTo("GameSeries");
        }

        @Test
        void update_notFound() {
            when(gameSeriesService.updateGameSeries(any(), any()))
                    .thenThrow(new GameSeriesNotFoundException(SERIES_ID));

            graphQlTester
                    .document(UPDATE)
                    .execute()
                    .path("updateGameSeries.seriesId")
                    .entity(String.class)
                    .isEqualTo("300");
        }

        @Test
        void update_ended() {
            when(gameSeriesService.updateGameSeries(any(), any())).thenThrow(new GameSeriesEndedException(SERIES_ID));

            graphQlTester
                    .document(UPDATE)
                    .execute()
                    .path("updateGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("GameSeriesEndedError");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                        INTERVAL_WEEKS | REQUIRED       | A recurrence is required.
                        INTERVAL_WEEKS | OUT_OF_RANGE   | Repeat every 1 or 2 weeks.
                        COUNT          | OUT_OF_RANGE   | Occurrence count must be between 1 and 260.
                        UNTIL_DATE     | TOO_FAR        | The end date must be within 5 years of the first game.
                        UNTIL_DATE     | BEFORE_DTSTART | The end date must not be before the first game.
                        DTSTART        | TOO_FAR        | This start date puts the end date more than 5 years out.
                        DTSTART        | BEFORE_DTSTART | This start date is after the series end date.
                        """)
        void update_recurrenceInvalid_mapsFixedCopy(RecurrenceField field, String code, String message) {
            when(gameSeriesService.updateGameSeries(any(), any()))
                    .thenThrow(new RecurrenceInvalidException(field, code));

            graphQlTester
                    .document("""
                            mutation {
                              updateGameSeries(input: { seriesId: 300, recurrence: { intervalWeeks: 1 } }) {
                                __typename
                                ... on RecurrenceInvalidError { message field code }
                              }
                            }
                            """)
                    .execute()
                    .path("updateGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("RecurrenceInvalidError")
                    .path("updateGameSeries.message")
                    .entity(String.class)
                    .isEqualTo(message)
                    .path("updateGameSeries.field")
                    .entity(String.class)
                    .isEqualTo(field.name())
                    .path("updateGameSeries.code")
                    .entity(String.class)
                    .isEqualTo(code);
        }

        @Test
        void end_happyPath() {
            GameSeries ended = series();
            ended.setStatus(GameSeriesStatus.ENDED);
            when(gameSeriesService.endGameSeries(eq(SERIES_ID), any())).thenReturn(ended);

            graphQlTester
                    .document("""
                            mutation {
                              endGameSeries(seriesId: 300) {
                                ... on EndGameSeriesResponse { series { status } }
                              }
                            }
                            """)
                    .execute()
                    .path("endGameSeries.series.status")
                    .entity(String.class)
                    .isEqualTo("ENDED");
        }

        @Test
        void end_insufficientRole() {
            when(gameSeriesService.endGameSeries(eq(SERIES_ID), any()))
                    .thenThrow(new InsufficientGroupRoleException(GROUP_ID, "GROUP_ADMIN"));

            graphQlTester
                    .document("""
                            mutation { endGameSeries(seriesId: 300) { __typename } }
                            """)
                    .execute()
                    .path("endGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientGroupRoleError");
        }

        @Test
        void addSkipDate_returnsSeriesWithDate() {
            GameSeries skipped = series();
            skipped.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 5)});
            when(gameSeriesService.addGameSeriesSkipDate(eq(SERIES_ID), eq(LocalDate.of(2026, 5, 5)), any()))
                    .thenReturn(skipped);

            graphQlTester
                    .document("""
                            mutation {
                              addGameSeriesSkipDate(input: { seriesId: 300, date: "2026-05-05" }) {
                                ... on AddGameSeriesSkipDateResponse { series { skipDates } }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameSeriesSkipDate.series.skipDates[0]")
                    .entity(String.class)
                    .isEqualTo("2026-05-05");
        }

        @Test
        void addSkipDate_onAMaterializedOccurrence_isAnError() {
            when(gameSeriesService.addGameSeriesSkipDate(eq(SERIES_ID), eq(LocalDate.of(2026, 5, 5)), any()))
                    .thenThrow(new OccurrenceAlreadyMaterializedException(SERIES_ID, LocalDate.of(2026, 5, 5)));

            graphQlTester
                    .document("""
                            mutation {
                              addGameSeriesSkipDate(input: { seriesId: 300, date: "2026-05-05" }) {
                                __typename
                                ... on OccurrenceAlreadyMaterializedError { occurrenceDate }
                              }
                            }
                            """)
                    .execute()
                    .path("addGameSeriesSkipDate.__typename")
                    .entity(String.class)
                    .isEqualTo("OccurrenceAlreadyMaterializedError")
                    .path("addGameSeriesSkipDate.occurrenceDate")
                    .entity(String.class)
                    .isEqualTo("2026-05-05");
        }

        @Test
        void removeSkipDate_groupArchived() {
            when(gameSeriesService.removeGameSeriesSkipDate(eq(SERIES_ID), any(), any()))
                    .thenThrow(new GroupArchivedException(GROUP_ID));

            graphQlTester
                    .document("""
                            mutation {
                              removeGameSeriesSkipDate(input: { seriesId: 300, date: "2026-05-05" }) {
                                __typename
                                ... on GroupArchivedError { groupId }
                              }
                            }
                            """)
                    .execute()
                    .path("removeGameSeriesSkipDate.__typename")
                    .entity(String.class)
                    .isEqualTo("GroupArchivedError")
                    .path("removeGameSeriesSkipDate.groupId")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }

    @Nested
    class GroupGameSeriesAndOccurrences {

        @BeforeEach
        void stubGroup() {
            Group group = new Group();
            group.setId(GROUP_ID);
            GroupGraphQLDto groupDto = new GroupGraphQLDto();
            groupDto.setId(GROUP_ID);
            groupDto.setSlug("hoops");
            groupDto.setName("Hoops");
            groupDto.setVisibility(GroupVisibility.UNLISTED);
            groupDto.setStatus(GroupStatus.ACTIVE);
            groupDto.setTimezone("America/New_York");
            when(groupService.resolveByIdOrSlug(eq("99"), any())).thenReturn(Optional.of(group));
            when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                    .thenReturn(groupDto);
            when(gameSeriesService.findForGroup(eq(GROUP_ID), any(), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(series()), ScrollPosition::offset, false));
        }

        @Test
        void groupGameSeries_returnsConnection() {
            graphQlTester
                    .document("""
                            query {
                              group(idOrSlug: "99") {
                                gameSeries(first: 10) { edges { node { id name } } }
                              }
                            }
                            """)
                    .execute()
                    .path("group.gameSeries.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("300");
        }

        @Test
        void upcomingOccurrences_mapsSkipFlagAndMaterializedGame() {
            Game game = new Game();
            game.setId(900L);
            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(900L);
            when(gameSeriesService.upcomingOccurrences(
                            eq(SERIES_ID), eq(LocalDate.of(2026, 4, 21)), eq(LocalDate.of(2026, 4, 28)), any()))
                    .thenReturn(List.of(
                            new GameSeriesOccurrence(
                                    series(),
                                    LocalDate.of(2026, 4, 21),
                                    Instant.parse("2026-04-21T23:00:00Z"),
                                    true,
                                    null),
                            new GameSeriesOccurrence(
                                    series(),
                                    LocalDate.of(2026, 4, 28),
                                    Instant.parse("2026-04-28T23:00:00Z"),
                                    false,
                                    game)));
            when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of(900L, gameDto));

            graphQlTester
                    .document("""
                            query {
                              group(idOrSlug: "99") {
                                gameSeries(first: 10) {
                                  edges { node {
                                    upcomingOccurrences(from: "2026-04-21", to: "2026-04-28") {
                                      localOccurrenceDate startInstant isSkipped materializedGame { id }
                                    }
                                  } }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].isSkipped")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[0].materializedGame")
                    .valueIsNull()
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[1].materializedGame.id")
                    .entity(String.class)
                    .isEqualTo("900")
                    .path("group.gameSeries.edges[0].node.upcomingOccurrences[1].localOccurrenceDate")
                    .entity(String.class)
                    .isEqualTo("2026-04-28");
        }

        @Test
        void upcomingOccurrences_fromAfterTo_isAGraphQlError() {
            when(gameSeriesService.upcomingOccurrences(eq(SERIES_ID), any(), any(), any()))
                    .thenThrow(new IllegalArgumentException("from must not be after to"));

            graphQlTester
                    .document("""
                            query {
                              group(idOrSlug: "99") {
                                gameSeries(first: 10) {
                                  edges { node { upcomingOccurrences(from: "2026-05-01", to: "2026-04-01") { isSkipped } } }
                                }
                              }
                            }
                            """)
                    .execute()
                    .errors()
                    .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST)
                    .verify();
        }

        @Test
        void seriesGroup_resolves() {
            Group group = new Group();
            group.setId(GROUP_ID);
            when(groupService.findAllByIds(Set.of(GROUP_ID))).thenReturn(List.of(group));

            graphQlTester
                    .document("""
                            query {
                              group(idOrSlug: "99") {
                                gameSeries(first: 10) { edges { node { group { id } } } }
                              }
                            }
                            """)
                    .execute()
                    .path("group.gameSeries.edges[0].node.group.id")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }
}
