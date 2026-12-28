package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

@ExtendWith(OutputCaptureExtension.class)
class VenueIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final double LATITUDE = 34.05;
    private static final double LONGITUDE = -118.24;
    private static final String LOS_ANGELES = "America/Los_Angeles";
    private static final String NEW_YORK = "America/New_York";
    private static final String NO_VENUE = "place: { venueId: 9999999 }";

    private static final String POINT_AND_ADDRESS =
            "name address { street city state postalCode country } coordinates { latitude longitude }";
    private static final String PLACE =
            "court place { " + POINT_AND_ADDRESS + " venue { id " + POINT_AND_ADDRESS + " } }";

    private enum Way {
        CREATE,
        LOG,
        UPDATE,
        SCHEDULE,
        CREATE_SERIES,
        UPDATE_SERIES
    }

    private Account owner;
    private Account stranger;
    private String beachHall;

    @BeforeEach
    void signIn() {
        owner = account("venue-owner");
        stranger = account("venue-stranger");
        beachHall = venue("Beach Hall", LATITUDE, LONGITUDE);
    }

    @Test
    void aGameAtAVenue_showsTheVenueAsItsPlace_andIsPlayedInItsZone() {
        Map<String, Object> game = read(owner.tester(), created(at(beachHall) + ", court: \"Court 3\""));

        assertThat(game)
                .containsEntry("court", "Court 3")
                .containsEntry("place", placeAt(beachHall, "Beach Hall"))
                .containsEntry("timeZone", LOS_ANGELES)
                .containsEntry("localStart", tomorrow() + "T18:00");
    }

    @Test
    void aGameMovedToAVenue_andFromItToAPlaceOfItsOwn_keepsItsClockTime() {
        String gameId = created("place: { own: { name: \"A park\" } }, court: \"Side gate\"");

        change(owner, "updateGame(input: { id: %s, %s })".formatted(gameId, at(beachHall)));

        assertThat(read(owner.tester(), gameId))
                .containsEntry("court", null)
                .containsEntry("place", placeAt(beachHall, "Beach Hall"))
                .containsEntry("timeZone", LOS_ANGELES)
                .containsEntry("localStart", tomorrow() + "T18:00");

        change(owner, "updateGame(input: { id: %s, place: { own: { name: \"A park\" } } })".formatted(gameId));

        assertThat(map(read(owner.tester(), gameId).get("place")))
                .containsEntry("name", "A park")
                .containsEntry("venue", null);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aVenueThatDoesNotExist_isRefused_howeverItIsSent(Way way, CapturedOutput output) {
        String call = call(way);

        assertRefused(owner, call.formatted(NO_VENUE));

        assertThat(output.getAll()).doesNotContain(DataIntegrityViolationException.class.getSimpleName());
        assertThat(mutationTypename(owner, call.formatted(at(beachHall)))).endsWith("Response");
    }

    @Test
    void ofSeveralScheduledGames_onlyTheOneAtAVenueThatDoesNotExist_isRefused() {
        String game = scheduledGame();

        Map<String, Object> answer = mutation(
                owner,
                "createScheduledGames(input: { games: [%s, %s, %s] })"
                        .formatted(
                                game.formatted(at(beachHall)),
                                game.formatted(NO_VENUE),
                                game.formatted("place: { own: { name: \"A park\" } }")),
                "... on CreateScheduledGamesBatchResponse { results { result { __typename } } }");

        assertThat((List<?>) answer.get("results"))
                .extracting(row -> map(map(row).get("result")).get("__typename"))
                .containsExactly("CreateScheduledGameResponse", "RefusedError", "CreateScheduledGameResponse");
    }

    @Test
    void nearMe_findsAGameByThePointOfItsVenue_besideGamesAtTheirOwnPlaces() {
        String atTheVenue = created(at(beachHall));
        String besideIt = created(ownPlace(LATITUDE + 0.01));
        String further = created(at(venue("Hill Hall", LATITUDE + 0.02, LONGITUDE)));
        created(at(venue("Far Hall", LATITUDE + 1, LONGITUDE)));
        created("place: { own: { name: \"A park\" } }");

        assertThat(near(stranger.tester(), "first: 10")).containsExactly(atTheVenue, besideIt, further);
        assertThat(near(graphQlTester, "first: 10")).containsExactly(atTheVenue, besideIt, further);
        assertThat(distancesNear(stranger.tester()))
                .satisfiesExactly(
                        here -> assertThat(here).isLessThan(1),
                        aKilometreAway -> assertThat(aKilometreAway).isBetween(1000.0, 1200.0),
                        twoKilometresAway -> assertThat(twoKilometresAway).isBetween(2000.0, 2400.0));
    }

    @Test
    void nearMe_goesOnToTheNextPage_byTheDistanceToTheVenue() {
        String first = created(at(beachHall));
        String second = created(at(venue("Hill Hall", LATITUDE + 0.02, LONGITUDE)));

        String cursor = stranger.tester()
                .document(nearQuery("first: 1", "pageInfo { endCursor }"))
                .execute()
                .path("games.pageInfo.endCursor")
                .entity(String.class)
                .get();

        assertThat(near(stranger.tester(), "first: 1")).containsExactly(first);
        assertThat(near(stranger.tester(), "first: 5, after: \"%s\"".formatted(cursor)))
                .containsExactly(second);
    }

    @Test
    void nearMe_fillsAStrangersPage_withoutThePrivateGameAtAVenue() {
        String privateGame = created(at(beachHall), GameVisibility.PRIVATE);
        String publicGame = created(at(venue("Hill Hall", LATITUDE + 0.02, LONGITUDE)));

        assertThat(near(stranger.tester(), "first: 1")).containsExactly(publicGame);
        assertThat(near(graphQlTester, "first: 1")).containsExactly(publicGame);
        assertThat(near(owner.tester(), "first: 1")).containsExactly(privateGame);
    }

    @Test
    void onceAGameHasEnded_everybodyStillSeesItsVenueAndCourt_andFindsItNearMe() {
        String gameId = created(at(beachHall) + ", court: \"Court 3\"");

        end(gameId);

        for (HttpGraphQlTester reader : List.of(owner.tester(), stranger.tester(), graphQlTester)) {
            assertThat(read(reader, gameId))
                    .containsEntry("court", "Court 3")
                    .containsEntry("place", placeAt(beachHall, "Beach Hall"));
            assertThat(near(reader, "first: 10")).containsExactly(gameId);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aListOfGames_readsItsVenuesWithTheSameStatements_howeverManyThereAre(boolean ended) {
        gameAtANewVenue(ended);
        long forOne = statementsOfAListOf(1);
        for (int more = 0; more < 3; more++) {
            gameAtANewVenue(ended);
        }

        assertThat(statementsOfAListOf(4)).isEqualTo(forOne);
    }

    @Test
    void aListOfWeeklyGames_readsItsVenuesWithTheSameStatements_howeverManyThereAre() {
        String groupId = group();
        series(groupId, at(beachHall));
        long forOne = statementsOfTheSeriesOf(groupId, 1);
        for (int more = 0; more < 3; more++) {
            series(groupId, at(venue("Hall " + more, LATITUDE, LONGITUDE)));
        }

        assertThat(statementsOfTheSeriesOf(groupId, 4)).isEqualTo(forOne);
    }

    @Test
    void aWeeklyGameWithoutAPlace_hasNone_besideOneAtAVenue() {
        String groupId = group();
        String nowhere = series(groupId, "court: null");
        String atTheVenue = series(groupId, at(beachHall));

        assertThat(seriesOf(groupId, nowhere)).containsEntry("place", null).containsEntry("court", null);
        assertThat(owner.tester()
                        .document(
                                "query { group(idOrSlug: \"%s\") { gameSeries(first: 10) { edges { node { id %s } } } } }"
                                        .formatted(groupId, PLACE))
                        .execute()
                        .path("group.gameSeries.edges[*].node")
                        .entityList(MAP)
                        .get())
                .satisfiesExactlyInAnyOrder(
                        weekly ->
                                assertThat(weekly).containsEntry("id", nowhere).containsEntry("place", null),
                        weekly -> assertThat(weekly)
                                .containsEntry("id", atTheVenue)
                                .containsEntry("place", placeAt(beachHall, "Beach Hall")));
    }

    @Test
    void aCalendar_readsItsVenuesWithTheSameStatements_howeverManyThereAre() {
        String groupId = group();
        weeklyGameWithOneGameAtANewVenue(groupId);
        String calendar = groupFeedPath(owner.tester(), groupId);
        long forOne = venueReadsOf(calendar);
        for (int more = 0; more < 3; more++) {
            weeklyGameWithOneGameAtANewVenue(groupId);
        }

        assertThat(forOne).isPositive();
        assertThat(venueReadsOf(calendar)).isEqualTo(forOne);
    }

    @Test
    void aWeeklyGameAtAVenue_givesItToItsGames_andToTheCalendar() {
        String groupId = group();
        String seriesId = series(groupId, at(beachHall) + ", court: \"Court 1\"");

        assertThat(seriesOf(groupId, seriesId))
                .containsEntry("court", "Court 1")
                .containsEntry("place", placeAt(beachHall, "Beach Hall"));
        assertThat(http("GET", groupFeedPath(owner.tester(), groupId)).body())
                .contains("LOCATION:Beach Hall\\, Court 1\\, 12 Example Street");
        assertThat(read(owner.tester(), gameOn(seriesId, tomorrow())))
                .containsEntry("court", "Court 1")
                .containsEntry("place", placeAt(beachHall, "Beach Hall"))
                .containsEntry("timeZone", LOS_ANGELES)
                .containsEntry("localStart", tomorrow() + "T19:00");
    }

    @Test
    void aWeeklyGameThatMovesToAVenue_takesItsGamesWithIt_butNotTheOneSomebodyMoved() {
        String groupId = group();
        String recCenter = venue("Rec Center", 40.71, -74.0);
        String seriesId = series(groupId, at(recCenter));
        String untouched = gameOn(seriesId, tomorrow());
        String movedByHand = gameOn(seriesId, tomorrow().plusDays(1));
        String otherHall = venue("Other Hall", 40.71, -74.0);
        change(owner, "updateGame(input: { id: %s, %s })".formatted(movedByHand, at(otherHall)));

        change(
                owner,
                "updateGameSeries(input: { seriesId: %s, %s, court: \"Court 4\" })".formatted(seriesId, at(beachHall)));

        assertThat(read(owner.tester(), untouched))
                .containsEntry("court", "Court 4")
                .containsEntry("place", placeAt(beachHall, "Beach Hall"))
                .containsEntry("timeZone", LOS_ANGELES)
                .containsEntry("localStart", tomorrow() + "T19:00");
        assertThat(map(map(read(owner.tester(), movedByHand).get("place")).get("venue")))
                .containsEntry("id", otherHall);
        assertThat(read(owner.tester(), movedByHand)).containsEntry("timeZone", NEW_YORK);
    }

    private String call(Way way) {
        return switch (way) {
            case CREATE -> createCall(GameVisibility.PUBLIC);
            case LOG ->
                "logGame(input: "
                        + input(
                                TENNIS_SINGLES,
                                yesterdayInChicago(),
                                side(owner, me(), null),
                                side(owner, guest("Dave"), null),
                                "%s")
                        + ")";
            case UPDATE -> "updateGame(input: { id: " + created("description: \"To move\"") + ", %s })";
            case SCHEDULE -> "createScheduledGame(input: " + scheduledGame() + ")";
            case CREATE_SERIES -> seriesCall(group());
            case UPDATE_SERIES -> "updateGameSeries(input: { seriesId: " + series(group(), "court: null") + ", %s })";
        };
    }

    private static String createCall(GameVisibility visibility) {
        return "createGame(input: { requestId: \"" + UUID.randomUUID() + "\", localStart: \"" + tomorrow()
                + "T18:00\", timeZone: \"UTC\", sport: " + TENNIS_SINGLES + ", visibility: " + visibility + ", %s })";
    }

    private String scheduledGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Venue Org"), "Venue League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        return "{ leagueId: %s, seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"2030-01-08T19:00\", "
                        .formatted(
                                leagueId,
                                seasonId,
                                leagues.createTeam(seasonId, "Home"),
                                leagues.createTeam(seasonId, "Away"))
                + "%s }";
    }

    private String group() {
        return new GroupTestFixtures(owner.tester()).createGroup("Evening Singles");
    }

    private static String seriesCall(String groupId) {
        return "createGameSeries(input: { groupId: " + groupId
                + ", recurrence: { byDay: [MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY] }, dtstart: \""
                + LocalDateTime.of(tomorrow(), LocalTime.of(19, 0))
                + "\", durationMinutes: 90, gameDefaults: " + TENNIS_SINGLES + ", %s })";
    }

    private String series(String groupId, String place) {
        Map<String, Object> answer = mutation(
                owner, seriesCall(groupId).formatted(place), "... on CreateGameSeriesResponse { series { id } }");
        assertThat(answer).containsEntry("__typename", "CreateGameSeriesResponse");
        return (String) map(answer.get("series")).get("id");
    }

    private String gameOn(String seriesId, LocalDate date) {
        Map<String, Object> answer = mutation(
                owner,
                "createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: \"%s\" })"
                        .formatted(seriesId, date),
                "... on CreateGameFromSeriesOccurrenceResponse { game { id } }");
        return (String) map(answer.get("game")).get("id");
    }

    private Map<String, Object> seriesOf(String groupId, String seriesId) {
        return owner.tester()
                .document("query { group(idOrSlug: \"%s\") { series(id: %s) { %s } } }"
                        .formatted(groupId, seriesId, PLACE))
                .execute()
                .path("group.series")
                .entity(MAP)
                .get();
    }

    private String created(String details) {
        return created(details, GameVisibility.PUBLIC);
    }

    private String created(String details, GameVisibility visibility) {
        Map<String, Object> answer =
                mutation(owner, createCall(visibility).formatted(details), "... on CreateGameResponse { game { id } }");
        assertThat(answer).containsEntry("__typename", "CreateGameResponse");
        return (String) map(answer.get("game")).get("id");
    }

    private void gameAtANewVenue(boolean ended) {
        String gameId = created(at(venue("A hall", LATITUDE, LONGITUDE)));
        if (ended) {
            end(gameId);
        }
    }

    private void end(String gameId) {
        change(owner, "startGame(input: { id: %s })".formatted(gameId));
        change(owner, "endGame(input: { id: %s })".formatted(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private long statementsOfAListOf(int games) {
        return StatementCounter.preparedStatements(() -> stranger.tester()
                        .document("query { games(input: {}, first: 10) { edges { node { " + PLACE + " } } } }")
                        .execute()
                        .path("games.edges[*].node.place.venue.id")
                        .entityList(String.class)
                        .hasSize(games))
                .count();
    }

    private long statementsOfTheSeriesOf(String groupId, int series) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                        .document(
                                "query { group(idOrSlug: \"%s\") { gameSeries(first: 10) { edges { node { %s } } } } }"
                                        .formatted(groupId, PLACE))
                        .execute()
                        .path("group.gameSeries.edges[*].node.place.venue.id")
                        .entityList(String.class)
                        .hasSize(series))
                .count();
    }

    private void weeklyGameWithOneGameAtANewVenue(String groupId) {
        gameOn(series(groupId, at(venue("A hall", LATITUDE, LONGITUDE))), tomorrow());
    }

    private long venueReadsOf(String calendar) {
        return StatementCounter.statementsOnEveryThread(
                        () -> assertThat(http("GET", calendar).body()).contains("LOCATION:A hall"))
                .statements()
                .stream()
                .filter(statement -> statement.sql().contains("from venue "))
                .count();
    }

    private static List<String> near(HttpGraphQlTester reader, String page) {
        return reader.document(nearQuery(page, "edges { node { id } }"))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static List<Double> distancesNear(HttpGraphQlTester reader) {
        return reader.document(nearQuery("first: 10", "edges { distance }"))
                .execute()
                .path("games.edges[*].distance")
                .entityList(Double.class)
                .get();
    }

    private static String nearQuery(String page, String selection) {
        return """
                query { games(
                  input: { nearLocation: { latitude: %s, longitude: %s, radiusMeters: 5000 } }
                  sort: [{ field: DISTANCE, direction: ASC }]
                  %s
                ) { %s } }
                """.formatted(LATITUDE, LONGITUDE, page, selection);
    }

    private static Map<String, Object> read(HttpGraphQlTester reader, String gameId) {
        return reader.document("query { game(id: %s) { timeZone localStart %s } }".formatted(gameId, PLACE))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private static String at(String venueId) {
        return "place: { venueId: " + venueId + " }";
    }

    private static String ownPlace(double latitude) {
        return """
                place: { own: {
                  name: "A yard", address: { city: "Test City", country: "US" }
                  coordinates: { latitude: %s, longitude: %s }
                } }""".formatted(latitude, LONGITUDE);
    }

    private static Map<String, Object> placeAt(String venueId, String name) {
        Map<String, Object> address =
                new HashMap<>(Map.of("street", "12 Example Street", "city", "Test City", "country", "US"));
        address.put("state", null);
        address.put("postalCode", null);
        Map<String, Object> shown = Map.of(
                "name", name, "address", address, "coordinates", Map.of("latitude", LATITUDE, "longitude", LONGITUDE));
        Map<String, Object> venue = new HashMap<>(shown);
        venue.put("id", venueId);
        Map<String, Object> place = new HashMap<>(shown);
        place.put("venue", venue);
        return place;
    }

    private static LocalDate tomorrow() {
        return LocalDate.now(ZoneId.of(LOS_ANGELES)).plusDays(1);
    }
}
