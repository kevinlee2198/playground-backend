package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class PlaceAfterTheGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String PLAYER_SUB = "place-after-player";
    private static final String STRANGER_SUB = "place-after-stranger";

    private static final String AT_A_YARD = """
            place: { own: {
              name: "A yard",
              address: { street: "12 Example Street", city: "Test City", state: "TX", postalCode: "12345", country: "US" },
              coordinates: { latitude: 40.7, longitude: -74.0 }
            } },
            court: "Court 3"
            """;
    private static final String NEAR_THE_YARD =
            "nearLocation: { latitude: 40.7, longitude: -74.0, radiusMeters: 1000 }";
    private static final String PLACE = "court place { name address { street city state postalCode country }"
            + " coordinates { latitude longitude } }";

    private static final Map<String, Object> THE_WHOLE_PLACE =
            placeWith("Court 3", "A yard", "12 Example Street", "12345", Map.of("latitude", 40.7, "longitude", -74.0));
    private static final Map<String, Object> ONLY_ITS_CITY = placeWith(null, null, null, null, null);

    private enum Reader {
        VISITOR,
        STRANGER,
        PLAYER,
        EDITOR,
        INVITED,
        ORGANIZER;

        private static final Set<Reader> INSIDE = EnumSet.of(PLAYER, EDITOR, INVITED, ORGANIZER);
    }

    private Map<Reader, HttpGraphQlTester> readers;
    private Account organizer;
    private Account player;

    @BeforeEach
    void signIn() {
        organizer = account("place-after-organizer");
        player = account(PLAYER_SUB);
        readers = new EnumMap<>(Map.of(
                Reader.VISITOR, graphQlTester,
                Reader.STRANGER, account(STRANGER_SUB).tester(),
                Reader.PLAYER, player.tester(),
                Reader.ORGANIZER, organizer.tester()));
    }

    @ParameterizedTest
    @EnumSource(names = {"PUBLIC", "PROTECTED"})
    void onceAGameHasEnded_onlyThePeopleInItSeeMoreThanTheCity(GameVisibility visibility) {
        String gameId = gameWithPeople(visibility);
        assertThat(readByEverybody(gameId)).isEqualTo(shownTo(EnumSet.allOf(Reader.class)));

        end(organizer, gameId);

        assertThat(readByEverybody(gameId)).isEqualTo(shownTo(Reader.INSIDE));
    }

    @Test
    void aLoggedGameOpenedByItsLink_showsOnlyTheCity() {
        String gameId = loggedGameId(logGameRaw(
                organizer,
                input(
                        UUID.randomUUID(),
                        GameVisibility.PUBLIC,
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(organizer, me(), null),
                        side(organizer, guest("Dave"), null),
                        AT_A_YARD)));
        String withLink =
                "query { game(id: %s, token: \"%s\") { %s } }".formatted(gameId, storedTokenOf(gameId), PLACE);

        assertThat(gameIn(readers.get(Reader.STRANGER), withLink)).isEqualTo(ONLY_ITS_CITY);
        assertThat(gameIn(graphQlTester, withLink)).isEqualTo(ONLY_ITS_CITY);
        assertThat(gameIn(organizer.tester(), withLink)).isEqualTo(THE_WHOLE_PLACE);
    }

    @Test
    void aGameNobodyEnded_isOverTwoDaysLater() {
        String gameId = created(inDays(-2), GameVisibility.PUBLIC, AT_A_YARD);

        assertThat(read(readers.get(Reader.STRANGER), gameId)).isEqualTo(ONLY_ITS_CITY);
        assertThat(read(organizer.tester(), gameId)).isEqualTo(THE_WHOLE_PLACE);
    }

    @Test
    void aGameStartedAfterItsPlannedDay_isOverADayAfterItsRealStart() {
        String startedNow = created(inDays(-2), GameVisibility.PUBLIC, AT_A_YARD);
        change(organizer, "startGame(input: { id: %s })".formatted(startedNow));
        String startedYesterday = created(inDays(-2), GameVisibility.PUBLIC, AT_A_YARD);
        change(
                organizer,
                "startGame(input: { id: %s, startedAt: \"%s\" })"
                        .formatted(startedYesterday, Instant.now().minus(25, ChronoUnit.HOURS)));
        HttpGraphQlTester stranger = readers.get(Reader.STRANGER);

        assertThat(read(stranger, startedNow)).isEqualTo(THE_WHOLE_PLACE);
        assertThat(read(stranger, startedYesterday)).isEqualTo(ONLY_ITS_CITY);
        assertThat(foundByEverybody(NEAR_THE_YARD))
                .containsEntry(Reader.STRANGER, Set.of(startedNow))
                .containsEntry(Reader.ORGANIZER, Set.of(startedNow, startedYesterday));
    }

    @Test
    void aGameOfThreeDays_isNotOverOnItsSecondDay() {
        String gameId = created(inDays(-2), GameVisibility.PUBLIC, AT_A_YARD);
        jdbcTemplate.update(
                "UPDATE game SET end_date = start_date + interval '3 days' WHERE id = ?", Long.valueOf(gameId));

        assertThat(read(readers.get(Reader.STRANGER), gameId)).isEqualTo(THE_WHOLE_PLACE);
    }

    @Test
    void aTypedPlace_isGoneForAStrangerOnceTheGameHasEnded() {
        String gameId =
                created(inDays(3), GameVisibility.PUBLIC, "place: { own: { name: \"A yard\" } }, court: \"Side gate\"");
        HttpGraphQlTester stranger = readers.get(Reader.STRANGER);
        assertThat(read(stranger, gameId)).containsEntry("court", "Side gate");

        end(organizer, gameId);

        assertThat(read(stranger, gameId)).containsEntry("place", null).containsEntry("court", null);
        assertThat(read(organizer.tester(), gameId)).containsEntry("court", "Side gate");
    }

    @Test
    void theEventOfTheEnd_showsEachReaderTheirOwnPlace() {
        String gameId = gameWithPeople(GameVisibility.PUBLIC);
        change(organizer, "startGame(input: { id: %s })".formatted(gameId));
        String selection =
                "... on GameSubscriptionStartedEvent { game { %1$s } } ... on GameChangedEvent { game { %1$s } }"
                        .formatted(PLACE);

        try (GameEventFeed ofThePlayer = new GameEventFeed(authenticatedWsTester(PLAYER_SUB), gameId, selection);
                GameEventFeed ofTheStranger =
                        new GameEventFeed(authenticatedWsTester(STRANGER_SUB), gameId, selection)) {
            assertThat(ofThePlayer.next()).containsEntry("game", THE_WHOLE_PLACE);
            assertThat(ofTheStranger.next()).containsEntry("game", THE_WHOLE_PLACE);

            change(organizer, "endGame(input: { id: %s })".formatted(gameId));

            assertThat(ofThePlayer.next()).containsEntry("game", THE_WHOLE_PLACE);
            assertThat(ofTheStranger.next()).containsEntry("game", ONLY_ITS_CITY);
        }
    }

    @Test
    void aLeaguesGame_showsItsWholePlaceToAnAdmin_andTheCityToAMemberAndInTheCalendarWithoutAToken() {
        Account coAdmin = account("place-after-co-admin");
        Account member = account("place-after-member");
        LeagueTestFixtures leagues = new LeagueTestFixtures(organizer.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Places"), "Places", "PUBLIC");
        leagues.addMember(leagueId, coAdmin.tester(), coAdmin.id());
        leagues.promoteToAdmin(leagueId, coAdmin.id());
        leagues.addMember(leagueId, member.tester(), member.id());
        String seasonId = leagues.createSeason(leagueId);
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                leagues.createTeam(seasonId, "Home"),
                leagues.createTeam(seasonId, "Away"),
                "PUBLIC");
        change(organizer, "updateGame(input: { id: %s, %s })".formatted(gameId, AT_A_YARD));
        String calendar = leagueFeedPath(member.tester(), leagueId);
        assertThat(calendar).doesNotContain("token");
        assertThat(locationsIn(calendar))
                .isEqualTo("LOCATION:A yard\\, Court 3\\, 12 Example Street\\, Test City\\, TX 12345\\, US");

        end(organizer, gameId);

        assertThat(read(coAdmin.tester(), gameId)).isEqualTo(THE_WHOLE_PLACE);
        assertThat(read(member.tester(), gameId)).isEqualTo(ONLY_ITS_CITY);
        assertThat(locationsIn(calendar)).isEqualTo("LOCATION:Test City\\, TX\\, US");
    }

    @Test
    void aGroupsGame_showsItsWholePlaceToMembers_untilTheyLeaveTheGroup() {
        Account member = account("place-after-group-member");
        GroupTestFixtures groups = new GroupTestFixtures(organizer.tester());
        String groupId = groups.createGroup("Places");
        groups.addGroupMember(groupId, member.id());
        String gameId = created(inDays(3), GameVisibility.PUBLIC, AT_A_YARD);
        jdbcTemplate.update("UPDATE game SET group_id = ? WHERE id = ?", Long.valueOf(groupId), Long.valueOf(gameId));
        String calendar = groupFeedPath(member.tester(), groupId);

        end(organizer, gameId);

        assertThat(read(member.tester(), gameId)).isEqualTo(THE_WHOLE_PLACE);
        assertThat(locationsIn(calendar)).contains("12 Example Street");
        assertThat(read(readers.get(Reader.STRANGER), gameId)).isEqualTo(ONLY_ITS_CITY);

        change(member, "leaveGroup(groupId: %s)".formatted(groupId));

        assertThat(read(member.tester(), gameId)).isEqualTo(ONLY_ITS_CITY);
    }

    @Test
    void aCancelledGame_showsItsWholePlaceOnlyToThePeopleInIt_alsoBeforeItsDate() {
        String gameId = gameWithPeople(GameVisibility.PUBLIC);

        change(organizer, "cancelGame(input: { gameId: %s })".formatted(gameId));

        assertThat(readByEverybody(gameId)).isEqualTo(shownTo(Reader.INSIDE));
    }

    @Test
    void nearMe_findsAnEndedGameOnlyForThePeopleInIt_whateverElseIsAsked() {
        String ended = gameWithPeople(GameVisibility.PUBLIC);
        String planned = created(inDays(3), GameVisibility.PUBLIC, AT_A_YARD);
        assertThat(foundByEverybody(NEAR_THE_YARD))
                .allSatisfy((_, found) -> assertThat(found).containsExactlyInAnyOrder(ended, planned));

        end(organizer, ended);

        String gamesOfThePlayer = NEAR_THE_YARD + ", userId: " + player.id();
        Map<Reader, Set<String>> near = foundByEverybody(NEAR_THE_YARD);
        Map<Reader, Set<String>> nearAndOfThePlayer = foundByEverybody(gamesOfThePlayer);
        for (Reader reader : readers.keySet()) {
            boolean inside = Reader.INSIDE.contains(reader);
            assertThat(near.get(reader)).as(reader.name()).isEqualTo(inside ? Set.of(ended, planned) : Set.of(planned));
            assertThat(nearAndOfThePlayer.get(reader)).as(reader.name()).isEqualTo(inside ? Set.of(ended) : Set.of());
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"STRANGER", "ORGANIZER"})
    void aListOfEndedGames_readsTheirPlacesWithTheSameStatements_howeverManyThereAre(Reader reader) {
        endedGame();
        long forOne = statementsOfAListOf(1, reader);
        for (int more = 0; more < 3; more++) {
            endedGame();
        }

        assertThat(statementsOfAListOf(4, reader)).isEqualTo(forOne);
    }

    private long statementsOfAListOf(int games, Reader reader) {
        Object shown = Reader.INSIDE.contains(reader) ? THE_WHOLE_PLACE : ONLY_ITS_CITY;
        return StatementCounter.preparedStatements(() -> readers.get(reader)
                        .document("query { games(input: { gameStatuses: [COMPLETE] }, first: 10) { edges { node { "
                                + PLACE + " } } } }")
                        .execute()
                        .path("games.edges[*].node")
                        .entityList(MAP)
                        .hasSize(games)
                        .satisfies(places -> assertThat(places).allMatch(shown::equals)))
                .count();
    }

    private void endedGame() {
        end(organizer, created(inDays(3), GameVisibility.PUBLIC, AT_A_YARD));
    }

    private String gameWithPeople(GameVisibility visibility) {
        String gameId = created(inDays(3), visibility, AT_A_YARD);
        Account editor = account("place-after-editor");
        Account invited = account("place-after-invited");
        readers.put(Reader.EDITOR, editor.tester());
        readers.put(Reader.INVITED, invited.tester());
        change(
                organizer,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %d } })".formatted(gameId, player.id()));
        change(organizer, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id()));
        change(organizer, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invited.id()));
        return gameId;
    }

    private String created(LocalDateTime start, GameVisibility visibility, String place) {
        Map<String, Object> answer = mutation(
                organizer,
                "createGame(input: { requestId: \"%s\", sport: %s, localStart: \"%s\", timeZone: \"UTC\", visibility: %s, %s })"
                        .formatted(UUID.randomUUID(), TENNIS_SINGLES, start, visibility, place),
                "... on CreateGameResponse { game { id } }");
        return (String) map(answer.get("game")).get("id");
    }

    private static LocalDateTime inDays(int days) {
        return LocalDateTime.now(ZoneOffset.UTC).plusDays(days).truncatedTo(ChronoUnit.MINUTES);
    }

    private static void end(Account manager, String gameId) {
        change(manager, "startGame(input: { id: %s })".formatted(gameId));
        change(manager, "endGame(input: { id: %s })".formatted(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private Map<Reader, Map<String, Object>> readByEverybody(String gameId) {
        return forEverybody(reader -> read(reader, gameId));
    }

    private Map<Reader, Map<String, Object>> shownTo(Set<Reader> inside) {
        Map<Reader, Map<String, Object>> shown = new EnumMap<>(Reader.class);
        readers.keySet()
                .forEach(reader -> shown.put(reader, inside.contains(reader) ? THE_WHOLE_PLACE : ONLY_ITS_CITY));
        return shown;
    }

    private Map<Reader, Set<String>> foundByEverybody(String filter) {
        return forEverybody(reader -> Set.copyOf(
                reader.document("query { games(input: { %s }, first: 10) { edges { node { id } } } }".formatted(filter))
                        .execute()
                        .path("games.edges[*].node.id")
                        .entityList(String.class)
                        .get()));
    }

    private <T> Map<Reader, T> forEverybody(Function<HttpGraphQlTester, T> question) {
        Map<Reader, T> answers = new EnumMap<>(Reader.class);
        readers.forEach((reader, tester) -> answers.put(reader, question.apply(tester)));
        return answers;
    }

    private static Map<String, Object> read(HttpGraphQlTester reader, String gameId) {
        return gameIn(reader, "query { game(id: %s) { %s } }".formatted(gameId, PLACE));
    }

    private static Map<String, Object> gameIn(HttpGraphQlTester reader, String query) {
        return reader.document(query).execute().path("game").entity(MAP).get();
    }

    private String locationsIn(String calendarPath) {
        List<String> lines = http("GET", calendarPath)
                .body()
                .lines()
                .filter(line -> line.startsWith("LOCATION"))
                .toList();
        return String.join("\n", lines);
    }

    private static Map<String, Object> placeWith(
            String court, String name, String street, String postalCode, Map<String, Object> coordinates) {
        Map<String, Object> address = new HashMap<>(Map.of("city", "Test City", "state", "TX", "country", "US"));
        address.put("street", street);
        address.put("postalCode", postalCode);
        Map<String, Object> place = new HashMap<>(Map.of("address", address));
        place.put("name", name);
        place.put("coordinates", coordinates);
        Map<String, Object> game = new HashMap<>(Map.of("place", place));
        game.put("court", court);
        return game;
    }
}
