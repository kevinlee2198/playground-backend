package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.GAME_CHANGED;
import static com.wilton.playground.integration.GameEventFeed.STARTED;
import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.security.ShareTokens;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;

@ExtendWith(OutputCaptureExtension.class)
class AnyoneWithTheLinkIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String STRANGER_SUB = "anyone-link-stranger";
    private static final Duration IN_A_WEEK = Duration.ofDays(7);
    private static final Duration BEGUN = Duration.ofHours(-1);
    private static final long NO_SUCH_GAME = 999_999_999L;
    private static final String ANSWER = "answerGame(input: { gameId: %s, answer: %s, token: $token })";
    private static final String JOIN_A_TEAM =
            "addAthlete(input: { requestId: \"%s\", gameId: %s, sideId: %s, athlete: { userId: %s }, token: $token })";
    private static final String MOVE = "moveAthlete(input: { athleteId: %s, sideId: %s, token: $token })";
    private static final String A_YARD = """
            place: { own: {
              name: "A yard",
              address: { street: "12 Example Street", city: "Test City", state: "TX", postalCode: "12345", country: "US" },
              coordinates: { latitude: 40.7, longitude: -74.0 }
            } }, court: "Court 3"
            """;

    private final List<String> knownTokens = new ArrayList<>();

    private Account owner;
    private Account stranger;

    @BeforeEach
    void setUp() {
        owner = account("anyone-link-owner");
        stranger = account(STRANGER_SUB);
    }

    @AfterEach
    void noTokenIsInTheLogs(CapturedOutput output) {
        awaitEventPublicationsDrained();
        assertThat(output.getAll()).as("the server logs").isNotEmpty();
        assertThat(knownTokens.stream().noneMatch(output.getAll()::contains))
                .as("no token in a log line")
                .isTrue();
    }

    @Test
    void theLink_comesWithTheChoice_goesWithIt_andIsANewOneTheNextTime() {
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        assertThat(linkOf(owner, gameId) == null).as("no link while public").isTrue();

        String first = opened(gameId);
        assertThat(canRead(stranger, gameId, first)).isTrue();
        assertThat(canRead(null, gameId, first)).isTrue();

        assertThat(choose(gameId, "LINK").equals(first))
                .as("the same choice again")
                .isTrue();

        assertThat(choose(gameId, "PRIVATE") == null)
                .as("no link while private")
                .isTrue();
        assertThat(canRead(stranger, gameId, first)).isFalse();

        String second = opened(gameId);
        assertThat(second.equals(first)).as("the old link again").isFalse();
        assertThat(canRead(stranger, gameId, first)).isFalse();
        assertThat(canRead(stranger, gameId, second)).isTrue();

        assertThat(choose(gameId, "PUBLIC") == null).as("no link while public").isTrue();
        assertThat(canRead(stranger, gameId, second)).isTrue();
        assertThat(linkOf(stranger, gameId) == null).isTrue();
    }

    @Test
    void aGameMadeForTheLink_hasOneFromTheStart() {
        String gameId = comingGame(owner, BASKETBALL, "LINK", IN_A_WEEK, null);

        String token = known(linkOf(owner, gameId));

        assertThat(canRead(stranger, gameId, null)).isFalse();
        assertThat(canRead(stranger, gameId, token)).isTrue();
    }

    @Test
    void withoutTheRightLink_everyReadAndEveryAct_isAnsweredLikeForAGameThatIsNotThere() {
        Sides sides = begunTeamGame();
        String gameId = sides.gameId();
        String old = opened(gameId);
        choose(gameId, "PRIVATE");
        opened(gameId);
        Long place = rosters.placeOf(gameId, owner.id());
        List<String> notTheLink = Arrays.asList(
                null,
                "",
                "short",
                known(ShareTokens.newToken()),
                old,
                opened(begunTeamGame().gameId()));

        for (String token : notTheLink) {
            for (Account reader : Arrays.asList(stranger, null)) {
                assertThat(errorsWithoutReference(read(reader, gameId, token)))
                        .isEqualTo(errorsWithoutReference(read(reader, NO_SUCH_GAME, token)))
                        .isNotEmpty();
            }
            assertThat(refusal(ANSWER.formatted(gameId, "IN"), token))
                    .isEqualTo(refusal(ANSWER.formatted(NO_SUCH_GAME, "IN"), token));
            assertThat(refusal(ANSWER.formatted(gameId, "OUT"), token))
                    .isEqualTo(refusal(ANSWER.formatted(NO_SUCH_GAME, "OUT"), token));
            assertThat(refusal(joinATeam(gameId, sides.first()), token))
                    .isEqualTo(refusal(joinATeam(NO_SUCH_GAME, sides.first()), token));
            assertThat(refusal(MOVE.formatted(place, sides.second()), token))
                    .isEqualTo(refusal(MOVE.formatted(NO_SUCH_GAME, NO_SUCH_GAME), token));
            assertThat(liveRefusal(gameId, token)).isEqualTo(liveRefusal(NO_SUCH_GAME, token));
        }
        assertThat(rosters.sidesOf(Long.valueOf(gameId))).hasSize(2);
        assertThat(placesOf(gameId)).containsExactly(owner.id());
    }

    @Test
    void aPlannedGameForTheLink_standsOnlyInTheListsOfItsOwnPeople() {
        Account player = account("anyone-link-player");
        Account follower = account("anyone-link-follower");
        followUser(follower.tester(), player.id());
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        done(player, sayIn(gameId));
        assertThat(gamesIn(follower, playedBy(player))).containsKey(gameId);
        assertThat(feedOf(follower)).containsKey(gameId);

        String token = opened(gameId);

        for (Account outsider : Arrays.asList(stranger, follower, null)) {
            assertThat(gamesIn(outsider, "")).isEmpty();
            assertThat(gamesIn(outsider, playedBy(player))).isEmpty();
        }
        assertThat(feedOf(follower)).isEmpty();
        assertThat(feedOf(stranger)).isEmpty();
        assertThat(gamesIn(player, "")).isEmpty();
        for (Map<String, String> own : List.of(
                gamesIn(player, "myGames: true"),
                gamesIn(player, playedBy(player)),
                gamesIn(owner, "organizedByMe: true"),
                feedOf(player))) {
            assertThat(own).containsOnlyKeys(gameId);
            assertThat(token.equals(own.get(gameId)))
                    .as("its people get the link")
                    .isTrue();
        }
    }

    @Test
    void aGroupsGameForTheLink_isInItsList_andOpensForOthersOnlyWithTheLink() {
        Account member = account("anyone-link-member");
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Link Games");
        groups.addMember(groupId, member.tester(), member.id());
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createSeriesOfOneGame(groupId));

        String token = opened(gameId);

        assertThat(token.equals(linkOf(member, gameId))).isTrue();
        Map<String, Object> group = field(
                body(
                        member,
                        "query { group(id: %s) { games(first: 5) { edges { node { id } } } } }".formatted(groupId)),
                "group");
        assertThat(nodes(map(group.get("games")))).containsExactly(Map.of("id", gameId));
        assertThat(canRead(stranger, gameId, null)).isFalse();
        assertThat(canRead(stranger, gameId, token)).isTrue();
        assertThat(gamesIn(stranger, "")).isEmpty();
    }

    @Test
    void whoHoldsTheLink_mayAnswer_andThenNeedsItNoMore() {
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        String token = opened(gameId);

        assertThat(gameIn(read(stranger, gameId, token)))
                .containsEntry("canAnswer", true)
                .containsEntry("canJoin", false)
                .containsEntry("canUpdate", false);
        assertThat(gameIn(read(null, gameId, token))).containsEntry("canAnswer", true);
        assertThat(act(stranger, ANSWER.formatted(gameId, "OUT"), token)).isEqualTo("AnswerGameResponse");
        assertThat(act(stranger, ANSWER.formatted(gameId, "IN"), token)).isEqualTo("AnswerGameResponse");

        assertThat(placesOf(gameId)).containsExactly(stranger.id());
        assertThat(token.equals(linkOf(stranger, gameId))).isTrue();
        choose(gameId, "PRIVATE");
        assertThat(canRead(stranger, gameId, null)).isTrue();
        assertThat(linkOf(stranger, gameId) == null).isTrue();
    }

    @Test
    void whoHoldsTheLink_mayJoinABegunGame_andChangeTeams() {
        Sides sides = begunTeamGame();
        String gameId = sides.gameId();
        String token = opened(gameId);

        assertThat(gameIn(read(stranger, gameId, token)))
                .extracting("sides")
                .asString()
                .contains("canJoin=true");
        assertThat(act(stranger, joinATeam(gameId, sides.first()), token)).isEqualTo(ATHLETE_ADDED);
        Long place = rosters.placeOf(gameId, stranger.id());
        assertThat(act(stranger, MOVE.formatted(place, sides.second()), null)).isEqualTo("RefusedError");
        assertThat(act(stranger, MOVE.formatted(place, sides.second()), token)).isEqualTo("MoveAthleteResponse");
        assertThat(rosters.placeOf(gameId, stranger.id())).isEqualTo(place);
    }

    @Test
    void whoAcceptedAnInvitation_joinsAGameForTheLinkWithoutIt() {
        Sides sides = begunTeamGame();
        opened(sides.gameId());
        Map<String, Object> sent = mutation(
                owner,
                "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(sides.gameId(), stranger.id()),
                "... on SendGameInvitationsResponse { invitations { id } }");
        Object invitationId = listOf(sent.get("invitations")).getFirst().get("id");
        done(stranger, "acceptGameInvitation(input: { invitationId: %s })".formatted(invitationId));

        done(stranger, addToTeam(sides.gameId(), sides.first(), stranger.id()));
    }

    @Test
    void whoHasNotAcceptedYet_seesTheGameAndItsLink_andJoinsWithThatLink() {
        Sides sides = begunTeamGame();
        opened(sides.gameId());
        done(
                owner,
                "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(sides.gameId(), stranger.id()));

        String shown = linkOf(stranger, sides.gameId());

        assertThat(gameIn(read(stranger, sides.gameId(), null)).get("sides").toString())
                .contains("canJoin=true");
        assertThat(act(stranger, joinATeam(sides.gameId(), sides.first()), null))
                .isEqualTo("RefusedError");
        assertThat(act(stranger, joinATeam(sides.gameId(), sides.first()), shown))
                .isEqualTo(ATHLETE_ADDED);
    }

    @Test
    void liveEvents_followTheLink_andEndWithIt() {
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        try (GameEventFeed withoutIt = GameEventFeed.listening(unauthenticatedWsTester(), gameId, "")) {
            String token = opened(gameId);
            assertThat(GameEventFeed.classificationOf(withoutIt.failureAfterEvents()))
                    .isEqualTo("FORBIDDEN");

            try (GameEventFeed withIt = listeningWith(authenticatedWsTester(STRANGER_SUB), gameId, token)) {
                done(owner, "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(gameId));
                assertThat(withIt.next()).containsEntry("__typename", GAME_CHANGED);

                choose(gameId, "PRIVATE");
                assertThat(GameEventFeed.classificationOf(withIt.failureAfterEvents()))
                        .isEqualTo("FORBIDDEN");
            }
        }
    }

    @Test
    void liveStatistics_reachWhoHoldsTheLink_withTheirGame() {
        Account player = account("anyone-link-player");
        String gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", player);
        String token = opened(gameId);

        try (GameEventFeed feed = listeningWith(authenticatedWsTester(STRANGER_SUB), gameId, token)) {
            saveOwnStats(player, StatsMutation.BASKETBALL, gameId, "assists: 3");

            Map<String, Object> event = feed.next();
            assertThat(event).containsEntry("__typename", STATS_CHANGED);
            assertThat(event.toString()).contains("game={id=" + gameId + "}");
        }
        assertStatsReadableOnlyWithToken(owner, stranger, "basketballStats", gameId);
        assertThat(gameIn(read(stranger, gameId, token)).get("stats").toString())
                .contains("game={id=" + gameId + "}");
    }

    @Test
    void aVisitorWithTheLink_seesNoNamesAndOnlyTheCity_whileWhoeverIsSignedInSeesAll() {
        Account player = account("anyone-link-player");
        String gameId = createdGame(
                owner, createGame(BASKETBALL, "LINK", IN_A_WEEK, null).replace("requestId:", A_YARD + ", requestId:"));
        String token = known(linkOf(owner, gameId));
        assertThat(act(player, ANSWER.formatted(gameId, "IN"), token)).isEqualTo("AnswerGameResponse");

        Map<String, Object> forAVisitor = gameIn(read(null, gameId, token));
        Map<String, Object> forAStranger = gameIn(read(stranger, gameId, token));

        for (String name : namesOf(player)) {
            assertThat(forAVisitor.toString()).doesNotContain(name);
        }
        assertThat(peopleIn(forAVisitor)).isNotEmpty().allMatch(AbstractGameRecordingIntegrationTest::isNameless);
        assertThat(nodes(map(forAVisitor.get("members")))).isEmpty();
        assertThat(forAVisitor.get("court")).isNull();
        assertThat(map(forAVisitor.get("place"))).containsEntry("name", null);
        assertThat(map(map(forAVisitor.get("place")).get("address")))
                .containsEntry("city", "Test City")
                .containsEntry("street", null);

        assertThat(peopleIn(forAStranger)).isNotEmpty().noneMatch(AbstractGameRecordingIntegrationTest::isNameless);
        assertThat(nodes(map(forAStranger.get("members")))).hasSize(1);
        assertThat(forAStranger).containsEntry("court", "Court 3");
        assertThat(map(forAStranger.get("place"))).containsEntry("name", "A yard");
    }

    @Test
    void aVisitorWithTheLink_seesNoMedia_whileWhoeverIsSignedInDoes() {
        String gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE");
        String token = opened(gameId);
        done(
                owner,
                "addGameMediaLink(input: { gameId: %s, url: \"https://www.youtube.com/watch?v=dQw4w9WgXcQ\" })"
                        .formatted(gameId));

        assertThat(mediaFor(null, gameId, token)).isEmpty();
        assertThat(mediaFor(stranger, gameId, token)).hasSize(1);
    }

    @Test
    void anOpenPage_endsAtTheNextEvent_onceTheGameHasAnotherLink() {
        Account player = account("anyone-link-player");
        String gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", player);

        try (GameEventFeed page = listeningWith(authenticatedWsTester(STRANGER_SUB), gameId, opened(gameId))) {
            replaceTheLink(gameId);
            saveOwnStats(player, StatsMutation.BASKETBALL, gameId, "assists: 3");
            assertThat(GameEventFeed.classificationOf(page.failure())).isEqualTo("FORBIDDEN");
        }
        String next = known(linkOf(owner, gameId));
        try (GameEventFeed page = listeningWith(authenticatedWsTester(STRANGER_SUB), gameId, next)) {
            replaceTheLink(gameId);
            done(owner, "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(gameId));
            assertThat(GameEventFeed.classificationOf(page.failure())).isEqualTo("FORBIDDEN");
        }
    }

    @Test
    void calledOffAndOnAgain_keepsTheLink_andReachesAnOpenPage() {
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", IN_A_WEEK, null);
        String token = opened(gameId);

        try (GameEventFeed page = listeningWith(authenticatedWsTester(STRANGER_SUB), gameId, token)) {
            done(owner, "cancelGame(input: { gameId: %s })".formatted(gameId));
            assertThat(page.next()).containsEntry("__typename", GAME_CHANGED);
            assertThat(gameIn(read(stranger, gameId, token))).containsEntry("canAnswer", false);

            done(owner, "resumeGame(input: { gameId: %s })".formatted(gameId));
            assertThat(page.next()).containsEntry("__typename", GAME_CHANGED);
            assertThat(gameIn(read(stranger, gameId, token))).containsEntry("canAnswer", true);
        }
    }

    private void replaceTheLink(String gameId) {
        jdbcTemplate.update(
                "UPDATE game SET share_token = ? WHERE id = ?", known(ShareTokens.newToken()), Long.valueOf(gameId));
    }

    private List<Map<String, Object>> mediaFor(Account reader, String gameId, String token) {
        return nodes(testerOf(reader)
                .document("query($token: String) { game(id: %s, token: $token) { media { edges { node { id } } } } }"
                        .formatted(gameId))
                .variable("token", token)
                .execute()
                .path("game.media")
                .entity(MAP)
                .get());
    }

    private Sides begunTeamGame() {
        String gameId = comingGame(owner, BASKETBALL, "PUBLIC", BEGUN, null);
        for (String name : List.of("Home", "Away")) {
            Object[] onTheSide = name.equals("Home") ? new Object[] {owner.id()} : new Object[0];
            done(owner, RosterMutations.addSide(gameId, name, onTheSide));
        }
        return sidesOf(gameId);
    }

    private static String joinATeam(Object gameId, Long sideId) {
        return JOIN_A_TEAM.formatted(UUID.randomUUID(), gameId, sideId, "%s");
    }

    private String opened(String gameId) {
        String token = choose(gameId, "LINK");
        assertThat(token != null).as("a link").isTrue();
        return token;
    }

    private String choose(String gameId, String visibility) {
        Map<String, Object> answer = mutation(
                owner,
                "updateGame(input: { id: %s, visibility: %s })".formatted(gameId, visibility),
                "... on UpdateGameResponse { game { visibility shareToken } }");
        Map<String, Object> game = map(answer.get("game"));
        assertThat(game).as("the changed game").isNotNull();
        assertThat(game.get("visibility")).isEqualTo(visibility);
        return known((String) game.get("shareToken"));
    }

    private String known(String token) {
        if (token != null) {
            knownTokens.add(token);
        }
        return token;
    }

    private static void done(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private String act(Account caller, String call, String token) {
        return (String) acted(caller, call, token).get("__typename");
    }

    private Map<String, Object> refusal(String call, String token) {
        Map<String, Object> answer = new HashMap<>(acted(stranger, call, token));
        assertThat(answer.remove("reference")).isNotNull();
        assertThat(answer).containsEntry("__typename", "RefusedError");
        return answer;
    }

    private Map<String, Object> acted(Account caller, String call, String token) {
        return caller.tester()
                .document(
                        "mutation($token: String) { act: %s { __typename ... on RefusedError { message reference } } }"
                                .formatted(call.replace("%s", String.valueOf(caller.id()))))
                .variable("token", token)
                .execute()
                .path("act")
                .entity(MAP)
                .get();
    }

    private Map<String, Object> read(Account reader, Object gameId, String token) {
        return testerOf(reader)
                .document("""
                        query($token: String) { game(id: %s, token: $token) {
                          id
                          canAnswer: can(action: ANSWER) canJoin: can(action: JOIN) canUpdate: can(action: UPDATE)
                          court place { name address { street city } }
                          members(first: 5) { edges { node { user { id } } } }
                          sides { canJoin: can(action: JOIN) athletes { person { name user { id } } } }
                          answers { withoutSide { person { name user { id } } } }
                          stats { basketball { game { id } athlete { person { name user { id } } } } }
                        } }
                        """.formatted(gameId))
                .variable("token", token)
                .execute()
                .returnResponse()
                .toMap();
    }

    private static Map<String, Object> gameIn(Map<String, Object> response) {
        assertThat(response.get("errors")).isNull();
        return map(map(response.get("data")).get("game"));
    }

    private boolean canRead(Account reader, String gameId, String token) {
        Map<String, Object> data = map(read(reader, gameId, token).get("data"));
        return data != null && data.get("game") != null;
    }

    private static List<Map<String, Object>> errorsWithoutReference(Map<String, Object> response) {
        List<Map<String, Object>> errors = new ArrayList<>();
        for (Map<String, Object> error : listOf(response.get("errors"))) {
            Map<String, Object> shown = new HashMap<>(error);
            shown.put("extensions", extensionsWithoutReference(map(error.get("extensions"))));
            errors.add(shown);
        }
        return errors;
    }

    private Map<String, Object> liveRefusal(Object gameId, String token) {
        try (GameEventFeed feed = feedWith(authenticatedWsTester(STRANGER_SUB), gameId, token)) {
            return GameEventFeed.errorWithoutReference(feed.failure());
        }
    }

    private static GameEventFeed listeningWith(WebSocketGraphQlTester subscriber, Object gameId, String token) {
        GameEventFeed feed = feedWith(subscriber, gameId, token);
        assertThat(feed.next()).containsEntry("__typename", STARTED);
        return feed;
    }

    private static GameEventFeed feedWith(WebSocketGraphQlTester subscriber, Object gameId, String token) {
        return new GameEventFeed(
                subscriber,
                String.valueOf(gameId),
                token,
                "... on GameStatsChangedEvent { stats { basketball { game { id } } } }");
    }

    private String linkOf(Account reader, String gameId) {
        Map<String, Object> game =
                field(body(reader, "query { game(id: %s) { shareToken } }".formatted(gameId)), "game");
        return (String) game.get("shareToken");
    }

    private static String playedBy(Account player) {
        return "userId: " + player.id();
    }

    private Map<String, String> gamesIn(Account reader, String filter) {
        return linkById(testerOf(reader)
                .document("query { games(input: { %s }, first: 50) { edges { node { id shareToken } } } }"
                        .formatted(filter))
                .execute()
                .path("games")
                .entity(MAP)
                .get());
    }

    private static Map<String, String> feedOf(Account reader) {
        return linkById(field(
                body(reader, "query { followingActivityFeed(first: 50) { edges { node { id shareToken } } } }"),
                "followingActivityFeed"));
    }

    private static Map<String, String> linkById(Map<String, Object> connection) {
        Map<String, String> links = new HashMap<>();
        nodes(connection).forEach(node -> links.put((String) node.get("id"), (String) node.get("shareToken")));
        return links;
    }

    private static List<Map<String, Object>> nodes(Map<String, Object> connection) {
        return listOf(connection.get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .toList();
    }

    private static List<Map<String, Object>> peopleIn(Map<String, Object> game) {
        return listOf(map(game.get("answers")).get("withoutSide")).stream()
                .map(athlete -> map(athlete.get("person")))
                .toList();
    }

    private List<Long> placesOf(String gameId) {
        return jdbcTemplate
                .queryForList(
                        "SELECT p.user_id FROM game_athlete a JOIN person p ON p.id = a.person_id WHERE a.game_id = ?",
                        Long.class,
                        Long.valueOf(gameId))
                .stream()
                .filter(Objects::nonNull)
                .toList();
    }

    private HttpGraphQlTester testerOf(Account reader) {
        return reader == null ? graphQlTester : reader.tester();
    }
}
