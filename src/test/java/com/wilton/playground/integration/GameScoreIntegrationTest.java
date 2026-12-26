package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.core.Disposable;

class GameScoreIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String OWNER_SUB = "score-owner";
    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final String SCORES = """
            revision
            participants(first: 10) { edges { node { id score {
              __typename
              ... on PointsScore { points }
              ... on SetsScore { setsWon sets { points } }
              ... on TennisScore { setsWon sets { games tiebreakPoints } }
            } } } }
            """;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account(OWNER_SUB);
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource
    void eachSport_isSavedAndRead(
            String sport,
            String metadata,
            String first,
            String second,
            Map<String, Object> firstScore,
            Map<String, Object> secondScore) {
        Sides sides = metadata.contains("SINGLES") ? singles(sport) : teams(sport, metadata, "PUBLIC");

        assertThat(save(owner, sides, first, second)).isEqualTo("SaveGameScoreResponse");

        assertThat(scoresOf(sides)).containsExactly(firstScore, secondScore);
    }

    static Stream<Arguments> eachSport_isSavedAndRead() {
        return Stream.of(
                Arguments.of("baseball", "{ innings: 9 }", "{ points: 4 }", "{ points: 0 }", points(4), points(0)),
                Arguments.of(
                        "basketball",
                        "{ format: FIVE_ON_FIVE }",
                        "{ points: 88 }",
                        "{ points: 91 }",
                        points(88),
                        points(91)),
                Arguments.of(
                        "football",
                        "{ format: FLAG_FOOTBALL }",
                        "{ points: 21 }",
                        "{ points: 21 }",
                        points(21),
                        points(21)),
                Arguments.of(
                        "volleyball",
                        "{ format: INDOOR }",
                        "{ sets: [{ points: 25 }, { points: 20 }, { points: 15 }] }",
                        "{ sets: [{ points: 20 }, { points: 25 }, { points: 10 }] }",
                        sets(2, 25, 20, 15),
                        sets(1, 20, 25, 10)),
                Arguments.of(
                        "pickleball",
                        "{ format: SINGLES }",
                        "{ sets: [{ points: 11 }, { points: 11 }] }",
                        "{ sets: [{ points: 7 }, { points: 9 }] }",
                        sets(2, 11, 11),
                        sets(0, 7, 9)),
                Arguments.of(
                        "tennis",
                        "{ format: SINGLES }",
                        "{ tennisSets: [{ games: 7, tiebreakPoints: 7 }, { games: 3 }] }",
                        "{ tennisSets: [{ games: 6, tiebreakPoints: 5 }, { games: 6 }] }",
                        tennis(1, tennisSet(7, 7), tennisSet(3, null)),
                        tennis(1, tennisSet(6, 5), tennisSet(6, null))));
    }

    @Test
    void aScoreNobodyEntered_isNull() {
        assertThat(scoresOf(basketball("PUBLIC"))).containsExactly(null, null);
        assertThat(scoresOf(singles("tennis"))).containsExactly(null, null);
    }

    @Test
    void aRefreshedLeagueTeam_keepsItsScore() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Score Org"), "Score League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String gameId = fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Home"),
                fixtures.createTeam(seasonId, "Away"),
                "PUBLIC");
        Sides sides = sidesOf(gameId, "team_instance");
        save(owner, sides, "{ points: 21 }", "{ points: 15 }");

        Map<String, Object> refreshed = mutation(
                owner,
                "refreshTeamInstanceFromTeam(input: { teamInstanceId: %d })".formatted(sides.first()),
                "... on RefreshTeamInstanceResponse { teamInstance { score { __typename ... on PointsScore { points } } } }");

        assertThat(map(refreshed.get("teamInstance"))).containsEntry("score", points(21));
    }

    @Test
    void theHighestNumbers_areSaved() {
        Sides basketball = basketball("PUBLIC");
        Sides volleyball = teams("volleyball", "{ format: INDOOR }", "PUBLIC");
        Sides tennis = singles("tennis");
        String sets = "{ sets: [%s] }".formatted(String.join(", ", Collections.nCopies(25, "{ points: 999 }")));

        assertThat(save(owner, basketball, "{ points: 999 }", "{ points: 998 }"))
                .isEqualTo("SaveGameScoreResponse");
        assertThat(save(owner, volleyball, sets, sets)).isEqualTo("SaveGameScoreResponse");
        assertThat(save(
                        owner,
                        tennis,
                        "{ tennisSets: [{ games: 99, tiebreakPoints: 99 }] }",
                        "{ tennisSets: [{ games: 98, tiebreakPoints: 97 }] }"))
                .isEqualTo("SaveGameScoreResponse");

        Integer[] points = Collections.nCopies(25, 999).toArray(Integer[]::new);
        assertThat(scoresOf(basketball)).containsExactly(points(999), points(998));
        assertThat(scoresOf(volleyball)).containsExactly(sets(0, points), sets(0, points));
        assertThat(scoresOf(tennis)).containsExactly(tennis(1, tennisSet(99, 99)), tennis(0, tennisSet(98, 97)));
    }

    @Test
    void aNumberOutOfRange_isInput() {
        assertNotSaved(basketball("PUBLIC"), "{ points: 1000 }", "{ points: 3 }", "InputError");
    }

    @Test
    void aWrongKind_isRefused() {
        assertNotSaved(
                basketball("PUBLIC"), "{ sets: [{ points: 25 }] }", "{ sets: [{ points: 20 }] }", "RefusedError");
    }

    @Test
    void theSameSideTwice_isRefused() {
        Sides sides = basketball("PUBLIC");

        assertNotSaved(
                new Sides(sides.gameId(), sides.first(), sides.first()),
                "{ points: 3 }",
                "{ points: 2 }",
                "RefusedError");
    }

    @Test
    void oneSideOnly_isAFaultyRequest() {
        Sides sides = basketball("PUBLIC");

        Refusal refusal = refusal(
                body(
                        owner,
                        "mutation { saveGameScore(input: { gameId: %s, sides: [{ participantId: %d, score: { points: 3 } }] }) { __typename } }"
                                .formatted(sides.gameId(), sides.first())),
                "saveGameScore");

        assertThat(refusal.classification()).isEqualTo("BAD_REQUEST");
        assertThat(scoresOf(sides)).containsExactly(null, null);
    }

    @Test
    void aSideOfAnotherGame_isRefused() {
        Sides game = basketball("PUBLIC");
        Sides otherGame = basketball("PUBLIC");
        save(owner, game, "{ points: 21 }", "{ points: 15 }");
        save(owner, otherGame, "{ points: 11 }", "{ points: 9 }");
        Map<String, Object> before = read(game);
        Map<String, Object> otherBefore = read(otherGame);

        assertThat(save(
                        owner,
                        new Sides(game.gameId(), game.first(), otherGame.second()),
                        "{ points: 3 }",
                        "{ points: 2 }"))
                .isEqualTo("RefusedError");

        assertThat(read(game)).isEqualTo(before);
        assertThat(read(otherGame)).isEqualTo(otherBefore);
    }

    @Test
    void aHiddenGame_isRefusedLikeAMissingOne() {
        Sides hidden = basketball("PRIVATE");
        Account stranger = account("score-stranger");
        save(owner, hidden, "{ points: 21 }", "{ points: 15 }");
        Map<String, Object> before = read(hidden);
        Sides missing = new Sides("999999999", hidden.first(), hidden.second());

        Map<String, Object> answer =
                refusalWithoutReference(stranger, saveGameScore(hidden, "{ points: 3 }", "{ points: 2 }"));

        assertThat(answer)
                .containsEntry("__typename", "RefusedError")
                .isEqualTo(refusalWithoutReference(stranger, saveGameScore(missing, "{ points: 3 }", "{ points: 2 }")));
        assertThat(read(hidden)).isEqualTo(before);
    }

    @Test
    void aSaveThatWaitsWhileTheOwnerCancels_isRefused() throws Exception {
        Sides sides = basketball("PUBLIC");

        List<String> answers;
        try (GameRowLockGate gate =
                new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(sides.gameId()))) {
            answers = gate.runInQueueOrder(
                    () -> mutationTypename(owner, "cancelGame(input: { gameId: %s })".formatted(sides.gameId())),
                    () -> save(owner, sides, "{ points: 21 }", "{ points: 15 }"));
        }

        assertThat(answers).containsExactly("CancelGameResponse", "RefusedError");
        assertThat(scoresOf(sides)).containsExactly(null, null);
    }

    @Test
    void oneSave_isOneEvent_andRaisesTheRevisionOnce() throws InterruptedException {
        Sides sides = basketball("PUBLIC");
        long revision = gameRevision(owner.tester(), sides.gameId());
        BlockingQueue<Map<String, Object>> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(sides, pushes);
        try {
            save(owner, sides, "{ points: 21 }", "{ points: 15 }");
            assertScorePush(next(pushes), revision + 1, 21, 15);

            save(owner, sides, "{ points: 23 }", "{ points: 17 }");
            assertScorePush(next(pushes), revision + 2, 23, 17);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void aRefusedSave_sendsNothing() throws InterruptedException {
        Sides sides = basketball("PUBLIC");
        Account stranger = account("score-stranger");
        long revision = gameRevision(owner.tester(), sides.gameId());
        BlockingQueue<Map<String, Object>> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(sides, pushes);
        try {
            assertThat(save(stranger, sides, "{ points: 3 }", "{ points: 2 }")).isEqualTo("RefusedError");
            assertThat(save(owner, sides, "{ points: 3 }", "{ points: 1000 }")).isEqualTo("InputError");
            assertThat(gameRevision(owner.tester(), sides.gameId())).isEqualTo(revision);

            save(owner, sides, "{ points: 21 }", "{ points: 15 }");

            assertScorePush(next(pushes), revision + 1, 21, 15);
        } finally {
            subscription.dispose();
        }
    }

    private void assertNotSaved(Sides sides, String first, String second, String answer) {
        Map<String, Object> before = read(sides);

        assertThat(save(owner, sides, first, second)).isEqualTo(answer);

        assertThat(read(sides)).isEqualTo(before);
    }

    private static void assertScorePush(Map<String, Object> event, long revision, int first, int second) {
        assertThat(event).containsEntry("__typename", "GameScoreUpdatedEvent");
        Map<String, Object> game = map(event.get("game"));
        assertThat(((Number) game.get("revision")).longValue()).isEqualTo(revision);
        assertThat(scoresIn(game)).containsExactly(points(first), points(second));
    }

    private Disposable subscribe(Sides sides, BlockingQueue<Map<String, Object>> pushes) throws InterruptedException {
        Disposable subscription = authenticatedWsTester(OWNER_SUB)
                .document("subscription { gameEvents(gameId: %s) { __typename game { %s } } }"
                        .formatted(sides.gameId(), SCORES))
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("gameEvents").entity(MAP).get())
                .subscribe(pushes::add);
        assertThat(next(pushes)).containsEntry("__typename", "GameSubscriptionStartedEvent");
        return subscription;
    }

    private static Map<String, Object> next(BlockingQueue<Map<String, Object>> pushes) throws InterruptedException {
        Map<String, Object> push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        return push;
    }

    private static String save(Account caller, Sides sides, String first, String second) {
        return mutationTypename(caller, saveGameScore(sides, first, second));
    }

    private Map<String, Object> read(Sides sides) {
        return field(body(owner, "query { game(id: %s) { %s } }".formatted(sides.gameId(), SCORES)), "game");
    }

    private List<Object> scoresOf(Sides sides) {
        return scoresIn(read(sides));
    }

    private static List<Object> scoresIn(Map<String, Object> game) {
        return ((List<?>) map(game.get("participants")).get("edges"))
                .stream().map(edge -> map(map(edge).get("node")).get("score")).toList();
    }

    private Sides basketball(String visibility) {
        return teams("basketball", "{ format: FIVE_ON_FIVE }", visibility);
    }

    private Sides teams(String sport, String metadata, String visibility) {
        String gameId = game(sport, metadata, visibility);
        for (String name : List.of("Home", "Away")) {
            addParticipant("teamInstance: { requestId: \"%s\", gameId: %s, name: \"%s\" }"
                    .formatted(UUID.randomUUID(), gameId, name));
        }
        return sidesOf(gameId, "team_instance");
    }

    private Sides singles(String sport) {
        String gameId = game(sport, "{ format: SINGLES }", "PUBLIC");
        for (Account player : List.of(owner, account("score-opponent"))) {
            addParticipant("individual: { gameId: %s, userId: %d }".formatted(gameId, player.id()));
        }
        return sidesOf(gameId, "individual_participant");
    }

    private String game(String sport, String metadata, String visibility) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: %s, visibility: %s } })"
                        .formatted(sport, UUID.randomUUID(), metadata, visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private void addParticipant(String participant) {
        assertThat(mutationTypename(owner, "addGameParticipant(input: { %s })".formatted(participant)))
                .isEqualTo("AddGameParticipantResponse");
    }

    private static Map<String, Object> points(int points) {
        return Map.of("__typename", "PointsScore", "points", points);
    }

    private static Map<String, Object> sets(int setsWon, Integer... points) {
        List<Map<String, Object>> sets = Stream.of(points)
                .map(each -> Map.<String, Object>of("points", each))
                .toList();
        return Map.of("__typename", "SetsScore", "setsWon", setsWon, "sets", sets);
    }

    @SafeVarargs
    private static Map<String, Object> tennis(int setsWon, Map<String, Object>... sets) {
        return Map.of("__typename", "TennisScore", "setsWon", setsWon, "sets", List.of(sets));
    }

    private static Map<String, Object> tennisSet(int games, Integer tiebreakPoints) {
        Map<String, Object> set = new HashMap<>();
        set.put("games", games);
        set.put("tiebreakPoints", tiebreakPoints);
        return set;
    }
}
