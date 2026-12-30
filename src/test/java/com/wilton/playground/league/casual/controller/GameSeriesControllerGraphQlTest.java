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
import com.wilton.playground.common.exception.InputNotAcceptedException;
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
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
@Import(GameMetadataResponseFactory.class)
class GameSeriesControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final String REQUEST_ID = "6f1c2f5e-3d0a-4a58-9a53-0f3a5b8f7c11";
    private static final LocalDate MAY_5 = LocalDate.of(2026, 5, 5);

    private static final String CREATE_INPUT = "requestId: \"" + REQUEST_ID + "\", groupId: 99, name: \"Tuesday Run\","
            + " days: [TUESDAY], firstDay: \"2026-04-21\", startTime: \"19:00\", durationMinutes: 90,"
            + " gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }";
    private static final String CREATE = "createGameSeries(input: { " + CREATE_INPUT;
    private static final String UPDATE = "updateGameSeries(input: { seriesId: 300, name: \"Renamed\"";

    @MockitoBean
    private GameSeriesService gameSeriesService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private Venues venues;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private ChatRoomService chatRoomService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @BeforeEach
    void setUp() {
        PlaygroundPrincipal principal = TestConstants.principal1();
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
        when(gameSeriesService.createGameSeries(any(), any())).thenReturn(series());
        when(gameSeriesService.updateGameSeries(any(), any())).thenReturn(series());
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setName("Tuesday Run");
        series.setEveryWeeks(1);
        series.setDays(new DayOfWeek[] {DayOfWeek.TUESDAY});
        series.setFirstDay(LocalDate.of(2026, 4, 21));
        series.setStartTime(LocalTime.of(19, 0));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        series.setPlace(new Place("Rec Center", null, null, "Court 3"));
        return series;
    }

    @ParameterizedTest
    @ValueSource(strings = {CREATE, UPDATE})
    void aPointThatIsNotOnTheEarth_isABadRequest(String call) {
        String mutation = call + ", place: { own: { address: { city: \"Test City\", country: \"US\" },"
                + " coordinates: { latitude: %s, longitude: 180 } } } })";

        assertBadRequest(mutation.formatted("90.1"));
        assertAccepted(mutation.formatted("90"));
    }

    @ParameterizedTest
    @ValueSource(strings = {CREATE, UPDATE})
    void aCourtIsAtMost50Characters(String call) {
        String mutation = call + ", place: { own: { name: \"Rec Center\" } }, court: \"%s\" })";

        assertBadRequest(mutation.formatted("a".repeat(51)));
        assertAccepted(mutation.formatted("a".repeat(50)));
    }

    @Test
    void aNewSeriesWithACourtButNoPlace_isABadRequest() {
        assertBadRequest(CREATE + ", court: \"Court 3\" })");
    }

    @Test
    void aSeriesIsEveryWeekOrEverySecondWeek() {
        assertBadRequest(CREATE + ", everyWeeks: 3 })");
        assertAccepted(CREATE + ", everyWeeks: 2 })");
    }

    @Test
    void aSeriesWithoutADay_isABadRequest() {
        assertBadRequest(CREATE.replace("[TUESDAY]", "[]") + " })");
    }

    private void assertBadRequest(String call) {
        graphQlTester
                .document("mutation { %s { __typename } }".formatted(call))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(ResponseError::getErrorType)
                        .containsExactly(ErrorType.BAD_REQUEST));
    }

    private void assertAccepted(String call) {
        graphQlTester
                .document("mutation { %s { __typename } }".formatted(call))
                .execute()
                .errors()
                .verify();
    }

    private void assertAnswer(String call, String expectedTypename) {
        graphQlTester
                .document("mutation { %s { __typename } }".formatted(call))
                .execute()
                .path(call.substring(0, call.indexOf('(')) + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    @Nested
    class CreateGameSeries {

        @Test
        void happyPath_passesTheRequestOn_andReturnsTheSeries() {
            graphQlTester
                    .document("mutation { " + CREATE + """
                            , place: { own: { name: "Rec Center" } }, court: "Court 3" }) {
                              ... on CreateGameSeriesResponse { series {
                                id everyWeeks days firstDay lastDay startTime durationMinutes places skipDates court
                                place { name }
                                gameDefaults { __typename ... on BasketballGameMetadata { format periods } }
                              } }
                            } }
                            """)
                    .execute()
                    .path("createGameSeries.series")
                    .matchesJson("""
                            {
                              "id": "300", "everyWeeks": 1, "days": ["TUESDAY"], "firstDay": "2026-04-21",
                              "lastDay": null, "startTime": "19:00", "durationMinutes": 90, "places": null,
                              "skipDates": [], "court": "Court 3", "place": { "name": "Rec Center" },
                              "gameDefaults": {
                                "__typename": "BasketballGameMetadata", "format": "FIVE_ON_FIVE", "periods": 4
                              }
                            }
                            """);

            ArgumentCaptor<CreateGameSeriesRequest> request = ArgumentCaptor.forClass(CreateGameSeriesRequest.class);
            verify(gameSeriesService).createGameSeries(request.capture(), any());
            assertThat(request.getValue().requestId()).isEqualTo(UUID.fromString(REQUEST_ID));
            assertThat(request.getValue().everyWeeks()).isEqualTo(1);
            assertThat(request.getValue().days()).containsExactly(DayOfWeek.TUESDAY);
            assertThat(request.getValue().firstDay()).isEqualTo(LocalDate.of(2026, 4, 21));
            assertThat(request.getValue().startTime()).isEqualTo(LocalTime.of(19, 0));
        }

        private static List<Arguments> refusals() {
            return List.of(
                    Arguments.of(new GroupNotFoundException(GROUP_ID), "GroupNotFoundError"),
                    Arguments.of(
                            new InsufficientGroupRoleException(GROUP_ID, "GROUP_ADMIN"), "InsufficientGroupRoleError"),
                    Arguments.of(new GroupArchivedException(GROUP_ID), "GroupArchivedError"),
                    Arguments.of(new InputNotAcceptedException(), "InputError"));
        }

        @ParameterizedTest
        @MethodSource("refusals")
        void aRefusal_isItsOwnAnswer(RuntimeException thrown, String expectedTypename) {
            when(gameSeriesService.createGameSeries(any(), any())).thenThrow(thrown);

            assertAnswer(CREATE + " })", expectedTypename);
        }
    }

    @Nested
    class UpdateEndAndSkipDates {

        private static final String END = "endGameSeries(seriesId: 300, lastDay: \"2026-05-05\")";
        private static final String SKIP = "addGameSeriesSkipDate(input: { seriesId: 300, date: \"2026-05-05\" })";
        private static final String UNSKIP = "removeGameSeriesSkipDate(input: { seriesId: 300, date: \"2026-05-05\" })";

        @Test
        void update_returnsTheSeries() {
            assertAnswer(UPDATE + " })", "UpdateGameSeriesResponse");
        }

        private static List<Arguments> refusals() {
            return List.of(
                    Arguments.of(new GameSeriesNotFoundException(SERIES_ID), "GameSeriesNotFoundError"),
                    Arguments.of(
                            new InsufficientGroupRoleException(GROUP_ID, "GROUP_ADMIN"), "InsufficientGroupRoleError"),
                    Arguments.of(new GroupArchivedException(GROUP_ID), "GroupArchivedError"),
                    Arguments.of(new GameSeriesEndedException(SERIES_ID), "GameSeriesEndedError"));
        }

        @ParameterizedTest
        @MethodSource("refusals")
        void aRefusedUpdateOrEnd_isItsOwnAnswer(RuntimeException thrown, String expectedTypename) {
            when(gameSeriesService.updateGameSeries(any(), any())).thenThrow(thrown);
            when(gameSeriesService.endGameSeries(any(), any(), any())).thenThrow(thrown);

            assertAnswer(UPDATE + " })", expectedTypename);
            assertAnswer(END, expectedTypename);
        }

        @Test
        void end_setsTheLastDay_andADayThatHasPassedIsInput() {
            GameSeries ended = series();
            ended.setLastDay(MAY_5);
            when(gameSeriesService.endGameSeries(eq(SERIES_ID), eq(MAY_5), any()))
                    .thenReturn(ended)
                    .thenThrow(new InputNotAcceptedException());

            graphQlTester
                    .document("mutation { %s { ... on EndGameSeriesResponse { series { lastDay } } } }".formatted(END))
                    .execute()
                    .path("endGameSeries.series.lastDay")
                    .entity(String.class)
                    .isEqualTo("2026-05-05");
            assertAnswer(END, "InputError");
        }

        @Test
        void addSkipDate_returnsSeriesWithDate() {
            GameSeries skipped = series();
            skipped.setSkipDates(new LocalDate[] {MAY_5});
            when(gameSeriesService.addGameSeriesSkipDate(eq(SERIES_ID), eq(MAY_5), any()))
                    .thenReturn(skipped);

            graphQlTester
                    .document("mutation { %s { ... on AddGameSeriesSkipDateResponse { series { skipDates } } } }"
                            .formatted(SKIP))
                    .execute()
                    .path("addGameSeriesSkipDate.series.skipDates[0]")
                    .entity(String.class)
                    .isEqualTo("2026-05-05");
        }

        @Test
        void addSkipDate_onADateThatHasItsGame_isAnError() {
            when(gameSeriesService.addGameSeriesSkipDate(eq(SERIES_ID), eq(MAY_5), any()))
                    .thenThrow(new OccurrenceAlreadyMaterializedException(SERIES_ID, MAY_5));

            assertAnswer(SKIP, "OccurrenceAlreadyMaterializedError");
        }

        @Test
        void removeSkipDate_groupArchived() {
            when(gameSeriesService.removeGameSeriesSkipDate(eq(SERIES_ID), any(), any()))
                    .thenThrow(new GroupArchivedException(GROUP_ID));

            assertAnswer(UNSKIP, "GroupArchivedError");
        }
    }

    @Nested
    class GameSeriesOfAGroup {

        @BeforeEach
        void stubGroup() {
            Group group = new Group();
            group.setId(GROUP_ID);
            GroupGraphQLDto groupDto = new GroupGraphQLDto();
            groupDto.setId(GROUP_ID);
            groupDto.setName("Hoops");
            groupDto.setStatus(GroupStatus.ACTIVE);
            groupDto.setTimezone("America/New_York");
            when(groupService.findReadable(eq(99L), any())).thenReturn(Optional.of(group));
            when(groupService.findAllByIds(Set.of(GROUP_ID))).thenReturn(List.of(group));
            when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                    .thenReturn(groupDto);
            GameSeries withoutGames = series();
            withoutGames.setId(301L);
            when(gameSeriesService.findForGroup(eq(GROUP_ID), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(series(), withoutGames), ScrollPosition::offset, false));
        }

        @Test
        void eachSeries_hasItsGroupAndItsComingGames() {
            Game game = new Game();
            game.setId(900L);
            GameGraphQLDto gameDto = new GameGraphQLDto();
            gameDto.setId(900L);
            when(gameSeriesService.findComingGames(Set.of(SERIES_ID, 301L)))
                    .thenReturn(Map.of(SERIES_ID, List.of(game)));
            when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of(900L, gameDto));

            graphQlTester
                    .document("""
                            query { group(id: "99") { gameSeries(first: 10) { edges { node {
                              id group { id } comingGames { id }
                            } } } } }
                            """)
                    .execute()
                    .path("group.gameSeries.edges[*].node")
                    .matchesJson("""
                            [
                              { "id": "300", "group": { "id": "99" }, "comingGames": [{ "id": "900" }] },
                              { "id": "301", "group": { "id": "99" }, "comingGames": [] }
                            ]
                            """);
        }
    }
}
