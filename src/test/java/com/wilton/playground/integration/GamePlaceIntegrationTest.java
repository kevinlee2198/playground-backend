package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(OutputCaptureExtension.class)
class GamePlaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String ADDRESS = "address: { street: \"12 Example Street\", city: \"Test City\","
            + " state: \"TX\", postalCode: \"12345\", country: \"US\" }";
    private static final LocalDateTime IN_2030 = LocalDateTime.of(2030, 1, 8, 19, 0);
    private static final String AT_A_PARK = "place: { own: { name: \"A park\" } }";
    private static final String PLACE = "court place { name address { street city state postalCode country }"
            + " coordinates { latitude longitude } }";

    private Account owner;

    private enum Way {
        CREATE,
        LOG,
        UPDATE,
        SCHEDULE,
        PUBLISH_A_SCHEDULE
    }

    @BeforeEach
    void signIn() {
        owner = account("game-place-owner");
    }

    @AfterEach
    void noPlaceWasLeftToTheDatabaseToRefuse(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain(DataIntegrityViolationException.class.getSimpleName());
    }

    @Test
    void twoGamesAtOneAddress_keepTheirOwnNamesAndPoints() {
        String first = created("place: { own: { name: \"North field\", " + ADDRESS
                + ", coordinates: { latitude: 40.7, longitude: -74.0 } } }, court: \"Court 1\"");
        String second = created("place: { own: { name: \"South field\", " + ADDRESS
                + ", coordinates: { latitude: 40.8, longitude: -74.1 } } }");

        Map<String, Object> address = Map.of(
                "street", "12 Example Street",
                "city", "Test City",
                "state", "TX",
                "postalCode", "12345",
                "country", "US");
        assertThat(read(first)).containsEntry("court", "Court 1");
        assertThat(map(read(first).get("place")))
                .containsEntry("name", "North field")
                .containsEntry("address", address)
                .containsEntry("coordinates", Map.of("latitude", 40.7, "longitude", -74.0));
        assertThat(read(second)).containsEntry("court", null);
        assertThat(map(read(second).get("place")))
                .containsEntry("name", "South field")
                .containsEntry("address", address)
                .containsEntry("coordinates", Map.of("latitude", 40.8, "longitude", -74.1));
    }

    @Test
    void aTypedNameWithoutAnAddress_isAPlace() {
        assertThat(map(read(created(AT_A_PARK)).get("place")))
                .containsEntry("name", "A park")
                .containsEntry("address", null)
                .containsEntry("coordinates", null);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aPlaceOnlyOfSpaces_isABadRequest_howeverItIsSent(Way way) {
        String call = call(way);

        assertBadRequest(call.formatted("place: { own: { name: \" \" } }"));
        assertThat(mutationTypename(owner, call.formatted(AT_A_PARK))).endsWith("Response");
    }

    @ParameterizedTest
    @EnumSource(
            value = Way.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {"UPDATE", "PUBLISH_A_SCHEDULE"})
    void aCourtWithoutAPlace_isABadRequest_inANewGame(Way way) {
        String call = call(way);

        assertBadRequest(call.formatted("court: \"Court 3\""));
        assertThat(mutationTypename(owner, call.formatted(AT_A_PARK + ", court: \"Court 3\"")))
                .endsWith("Response");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "place: { own: {} }",
                "place: { own: { name: \"A park\", coordinates: { latitude: 40.7, longitude: -74.0 } } }",
                "place: { own: { address: { city: \" \", country: \"US\" } } }",
                "place: { own: { address: { city: \"Test City\", country: \" \" } } }"
            })
    void aPlaceThatIsNotWhole_isABadRequest(String place) {
        assertBadRequest(call(Way.CREATE).formatted(place));
    }

    @Test
    void theLongestName_isTaken_andOneLetterMoreIsABadRequest() {
        String named = "place: { own: { name: \"%s\" } }";
        String longest = "a".repeat(200);

        assertBadRequest(call(Way.CREATE).formatted(named.formatted(longest + "a")));
        assertThat(map(read(created(named.formatted(longest))).get("place"))).containsEntry("name", longest);
    }

    @ParameterizedTest
    @CsvSource({"street, 200", "city, 100", "state, 100", "postalCode, 20", "country, 100"})
    void theLongestPartOfAnAddress_isTaken_andOneLetterMoreIsABadRequest(String part, int most) {
        String longest = "a".repeat(most);

        assertBadRequest(call(Way.CREATE).formatted(addressWith(part, longest + "a")));
        Map<String, Object> place =
                map(read(created(addressWith(part, longest))).get("place"));
        assertThat(map(place.get("address"))).containsEntry(part, longest);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aPointThatIsNotOnTheEarth_isABadRequest_howeverItIsSent(Way way) {
        String call = call(way);

        assertBadRequest(call.formatted(at("90.1", "-180")));
        assertThat(mutationTypename(owner, call.formatted(at("90", "-180")))).endsWith("Response");
    }

    @ParameterizedTest
    @CsvSource({"-90.1, 180", "-90, 180.1", "90, -180.1", "1e400, 0"})
    void aPointOutsideTheRange_isABadRequest(String latitude, String longitude) {
        assertBadRequest(call(Way.CREATE).formatted(at(latitude, longitude)));
        assertThat(created(at("-90", "180"))).isNotNull();
    }

    private static String at(String latitude, String longitude) {
        return "place: { own: { %s, coordinates: { latitude: %s, longitude: %s } } }"
                .formatted(ADDRESS, latitude, longitude);
    }

    private static String addressWith(String part, String text) {
        Map<String, String> parts = new HashMap<>(Map.of("city", "Test City", "country", "US"));
        parts.put(part, text);
        return parts.entrySet().stream()
                .map(entry -> "%s: \"%s\"".formatted(entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(", ", "place: { own: { address: { ", " } } }"));
    }

    @ParameterizedTest
    @EnumSource(value = Way.class, mode = EnumSource.Mode.EXCLUDE, names = "PUBLISH_A_SCHEDULE")
    void theLongestCourt_isTaken_andOneLetterMoreIsABadRequest_howeverItIsSent(Way way) {
        String call = call(way);
        String longest = "a".repeat(50);

        assertBadRequest(call.formatted(AT_A_PARK + ", court: \"" + longest + "a\""));
        assertThat(mutationTypename(owner, call.formatted(AT_A_PARK + ", court: \"" + longest + "\"")))
                .endsWith("Response");
    }

    @Test
    void aCourt_isRefusedWhileTheGameHasNoPlace() {
        String gameId = created("description: \"No place yet\"");

        assertRefused(owner, "updateGame(input: { id: %s, court: \"Court 3\" })".formatted(gameId));
        assertThat(update(gameId, AT_A_PARK + ", court: \"Court 3\"")).containsEntry("court", "Court 3");
        assertThat(update(gameId, "court: \"Court 4\"")).containsEntry("court", "Court 4");
    }

    @Test
    void twoChangesInOneRequest_eachAnswerWithTheirOwnPlace() {
        String gameId = created(AT_A_PARK);
        String change = "%s: updateGame(input: { id: " + gameId
                + ", place: { own: { name: \"%s\" } } }) { ... on UpdateGameResponse { game { place { name } } } }";

        var answer = owner.tester()
                .document("mutation { " + change.formatted("first", "North field") + " "
                        + change.formatted("second", "South field") + " }")
                .execute();

        answer.path("first.game.place.name").entity(String.class).isEqualTo("North field");
        answer.path("second.game.place.name").entity(String.class).isEqualTo("South field");
    }

    @Test
    void aListOfGames_readsTheirPlacesWithTheSameStatements_howeverManyThereAre() {
        created(AT_A_PARK);
        long forOne = statementsOfAListOf(1);
        for (int more = 0; more < 3; more++) {
            created(AT_A_PARK + ", court: \"Court " + more + "\"");
        }

        assertThat(statementsOfAListOf(4)).isEqualTo(forOne);
    }

    private long statementsOfAListOf(int games) {
        return StatementCounter.preparedStatements(() -> owner.tester()
                        .document("query { games(input: { organizedByMe: true }, first: 10) { edges { node { " + PLACE
                                + " } } } }")
                        .execute()
                        .path("games.edges[*].node.place.name")
                        .entityList(String.class)
                        .hasSize(games))
                .count();
    }

    private String call(Way way) {
        return switch (way) {
            case CREATE ->
                "createGame(input: { requestId: \"" + UUID.randomUUID()
                        + "\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\", sport: " + TENNIS_SINGLES
                        + ", %s })";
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
            case SCHEDULE ->
                inALeague((seasonId, home, away) ->
                        "createScheduledGame(input: { seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"%s\", "
                                        .formatted(seasonId, home, away, IN_2030)
                                + "%s })");
            case PUBLISH_A_SCHEDULE ->
                inALeague((seasonId, home, away) -> LeagueTestFixtures.publishSchedule(
                        seasonId, "%s,", List.of(LeagueTestFixtures.scheduleRow(home, away, IN_2030))));
        };
    }

    private interface LeagueCall {
        String of(String seasonId, String homeTeamId, String awayTeamId);
    }

    private String inALeague(LeagueCall call) {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Place Org"), "Place League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        return call.of(seasonId, leagues.createTeam(seasonId, "Home"), leagues.createTeam(seasonId, "Away"));
    }

    private String created(String details) {
        Map<String, Object> answer =
                mutation(owner, call(Way.CREATE).formatted(details), "... on CreateGameResponse { game { id } }");
        assertThat(answer).containsEntry("__typename", "CreateGameResponse");
        return (String) map(answer.get("game")).get("id");
    }

    private Map<String, Object> update(String gameId, String change) {
        Map<String, Object> answer = mutation(
                owner,
                "updateGame(input: { id: %s, %s })".formatted(gameId, change),
                "... on UpdateGameResponse { game { " + PLACE + " } }");
        assertThat(answer).containsEntry("__typename", "UpdateGameResponse");
        return map(answer.get("game"));
    }

    private Map<String, Object> read(String gameId) {
        return owner.tester()
                .document("query { game(id: %s) { %s } }".formatted(gameId, PLACE))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private void assertBadRequest(String call) {
        owner.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .isEqualTo(List.of("BAD_REQUEST")));
    }
}
