package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.security.ShareTokens;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class LinkReadIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final double COURT_LATITUDE = 41.8781;
    private static final double COURT_LONGITUDE = -87.6298;
    private static final String NEAR_THE_COURT = "nearLocation: { latitude: %s, longitude: %s, radiusMeters: 1000 }"
            .formatted(COURT_LATITUDE, COURT_LONGITUDE);
    private static final Answer FORBIDDEN_ANSWER = new Answer(
            "You do not have permission to access this resource.",
            List.of("game"),
            List.of("2:3"),
            Map.of("classification", "FORBIDDEN"));
    private static final List<String> VIEWER_CAN_FIELDS = List.of(
            "update",
            "delete",
            "start",
            "end",
            "cancel",
            "finalizeResults",
            "unfinalizeResults",
            "manageEditors",
            "invite",
            "enterStats",
            "enterOwnStats",
            "join",
            "leave",
            "addParticipants",
            "addMedia",
            "moderateMedia");

    private record Answer(String message, List<Object> path, List<String> locations, Map<String, Object> extensions) {}

    @Test
    void stranger_noToken_getsThePrivateGameAnswer() {
        Account logger = account("link-nt-logger");
        Account stranger = account("link-nt-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);

        List<Answer> answer = answerOf(stranger.tester(), gameId, null);

        assertThat(answer).isEqualTo(answerOf(stranger.tester(), plannedPrivateGame(logger), null));
        assertThat(answer).containsExactly(FORBIDDEN_ANSWER);
    }

    @Test
    void stranger_wrongToken_getsThePrivateGameAnswer() {
        Account logger = account("link-wt-logger");
        Account stranger = account("link-wt-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        String wrongToken = ShareTokens.newToken();
        assertThat(wrongToken.equals(tokenOf(logger, gameId))).isFalse();

        GraphQlTester.Response response = readGame(stranger.tester(), gameId, wrongToken);
        String raw = String.valueOf(response.returnResponse().toMap());
        List<Answer> answer = answerOf(response);

        assertThat(raw.contains(wrongToken)).isFalse();
        assertThat(answer).isEqualTo(answerOf(stranger.tester(), gameId, null));
        assertThat(answer).isEqualTo(answerOf(stranger.tester(), plannedPrivateGame(logger), null));
        assertThat(answer).containsExactly(FORBIDDEN_ANSWER);
    }

    @Test
    void anonymous_noToken_getsThePrivateGameAnswer() {
        Account logger = account("link-anon-nt-logger");
        String gameId = logged(logger, GameVisibility.PUBLIC);

        List<Answer> answer = answerOf(graphQlTester, gameId, null);

        assertThat(answer).isEqualTo(answerOf(graphQlTester, plannedPrivateGame(logger), null));
        assertThat(answer).containsExactly(FORBIDDEN_ANSWER);
    }

    @Test
    void stranger_validToken_readsTheGame_withParticipantsMediaAndMetadata() {
        Account logger = account("link-vt-logger");
        Account stranger = account("link-vt-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        assertThat(mutationTypename(
                        logger, "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL)))
                .isEqualTo("AddGameMediaLinkResponse");

        Map<String, Object> game = readGame(stranger.tester(), gameId, tokenOf(logger, gameId))
                .path("game")
                .entity(MAP)
                .get();

        assertThat(game).containsEntry("id", gameId).containsEntry("origin", "LOGGED");
        assertThat(map(game.get("metadata")))
                .containsEntry("__typename", "TennisGameMetadata")
                .containsEntry("format", "SINGLES");
        assertThat(participants(game))
                .containsExactlyInAnyOrder(
                        Map.of("__typename", "User", "id", String.valueOf(logger.id())),
                        Map.of("__typename", "GuestParticipant", "displayName", "Dave"));
        assertThat(nodes(map(game.get("media")))).hasSize(1);
    }

    @Test
    void anonymous_validToken_readsTheGame() {
        Account logger = account("link-anon-vt-logger");
        String gameId = logged(logger, GameVisibility.PUBLIC);

        Map<String, Object> game = readGame(graphQlTester, gameId, tokenOf(logger, gameId))
                .path("game")
                .entity(MAP)
                .get();

        assertThat(game).containsEntry("id", gameId);
        assertThat(participants(game))
                .containsExactlyInAnyOrder(
                        Map.of("__typename", "User", "id", String.valueOf(logger.id())),
                        Map.of("__typename", "GuestParticipant", "displayName", "Dave"));
    }

    @Test
    void tokenOfAnotherLoggedGame_opensNothing() {
        Account logger = account("link-other-logger");
        Account stranger = account("link-other-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        String otherGameId = logged(logger, GameVisibility.PUBLIC);

        List<Answer> answer = answerOf(stranger.tester(), gameId, tokenOf(logger, otherGameId));

        assertThat(answer).containsExactly(FORBIDDEN_ANSWER);
    }

    @Test
    void member_withAWrongToken_stillReadsTheGame() {
        Account logger = account("link-member-logger");
        String gameId = logged(logger, GameVisibility.PUBLIC);

        readGame(logger.tester(), gameId, ShareTokens.newToken())
                .path("game.id")
                .entity(String.class)
                .isEqualTo(gameId);
    }

    @Test
    void privateLoggedGame_validToken_strangerStillRefused() {
        Account logger = account("link-priv-logger");
        Account stranger = account("link-priv-stranger");
        String gameId = logged(logger, GameVisibility.PRIVATE);

        List<Answer> answer = answerOf(stranger.tester(), gameId, storedTokenOf(gameId));

        assertThat(answer).containsExactly(FORBIDDEN_ANSWER);
    }

    @Test
    void plannedPublicGame_unchanged_noTokenNeeded() {
        Account owner = account("link-planned-owner");
        Account stranger = account("link-planned-stranger");
        String gameId = createTennisSinglesGameAndGetId(owner.tester());

        readGame(stranger.tester(), gameId, null)
                .path("game.id")
                .entity(String.class)
                .isEqualTo(gameId)
                .path("game.origin")
                .entity(String.class)
                .isEqualTo("PLANNED");
    }

    @Test
    void stranger_validToken_viewerCanAllFalse() {
        Account logger = account("link-vc-logger");
        Account stranger = account("link-vc-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);

        Map<String, Object> viewerCan = readGame(stranger.tester(), gameId, tokenOf(logger, gameId))
                .path("game.viewerCan")
                .entity(MAP)
                .get();

        assertThat(viewerCan).containsOnlyKeys(VIEWER_CAN_FIELDS);
        assertThat(viewerCan.values()).containsOnly(false);
    }

    @Test
    void stranger_subscribeGameEvents_refused() {
        Account logger = account("link-ws-logger");
        account("link-ws-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        WebSocketGraphQlTester strangerWs = authenticatedWsTester("link-ws-stranger");

        Flux<Object> events = strangerWs
                .document("subscription { gameEvents(gameId: %s) { __typename } }".formatted(gameId))
                .executeSubscription()
                .toFlux("gameEvents", Object.class);

        StepVerifier.create(events).expectError().verify(Duration.ofSeconds(10));
    }

    @Test
    void discover_neverListsLoggedGames_signedInOrAnonymous_anyFilter() {
        Account logger = account("link-disc-logger");
        Account stranger = account("link-disc-stranger");
        String loggedId = loggedAtTheCourt(logger);
        String plannedId = plannedAtTheCourt(logger);

        for (HttpGraphQlTester reader : List.of(stranger.tester(), graphQlTester)) {
            for (String filter : List.of("", "sportType: TENNIS", NEAR_THE_COURT)) {
                assertThat(listedIds(reader, filter)).contains(plannedId).doesNotContain(loggedId);
            }
            assertThat(listedIds(reader, "gameStatus: COMPLETE")).doesNotContain(loggedId);
        }
        assertThat(listedIds(graphQlTester, "myGames: true")).doesNotContain(loggedId);
    }

    @Test
    void discover_ownLoggedGame_notListed_evenForTheLogger() {
        Account logger = account("link-disc-own-logger");
        String loggedId = loggedAtTheCourt(logger);
        String plannedId = plannedAtTheCourt(logger);

        for (String filter : List.of("", "sportType: TENNIS", NEAR_THE_COURT)) {
            assertThat(listedIds(logger.tester(), filter)).contains(plannedId).doesNotContain(loggedId);
        }
        assertThat(listedIds(logger.tester(), "gameStatus: COMPLETE")).doesNotContain(loggedId);
    }

    @Test
    void myGames_organizedByMe_listTheLoggersOwnLoggedGame() {
        Account logger = account("link-mine-logger");
        String publicId = logged(logger, GameVisibility.PUBLIC);
        String privateId = logged(logger, GameVisibility.PRIVATE);

        assertThat(listedIds(logger.tester(), "myGames: true")).containsExactlyInAnyOrder(publicId, privateId);
        assertThat(listedIds(logger.tester(), "organizedByMe: true")).containsExactlyInAnyOrder(publicId, privateId);
    }

    @Test
    void userIdList_visibleHistory_listsTheLoggedGame_withItsToken() {
        Account logger = account("link-ul-logger");
        Account stranger = account("link-ul-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        String token = tokenOf(logger, gameId);

        List<Map<String, Object>> listed = listedNodes(stranger.tester(), "userId: " + logger.id());

        assertThat(idsOf(listed)).containsExactly(gameId);
        assertThat(token.equals(listed.getFirst().get("shareToken"))).isTrue();
    }

    @Test
    void userIdList_hiddenHistory_empty() {
        Account logger = account("link-ul-hidden-logger");
        Account stranger = account("link-ul-hidden-stranger");
        logged(logger, GameVisibility.PUBLIC);
        setShowGameHistory(logger, false);

        assertThat(listedIds(stranger.tester(), "userId: " + logger.id())).isEmpty();
    }

    @Test
    void userIdList_anonymous_noLoggedGame() {
        Account logger = account("link-ul-anon-logger");
        String loggedId = logged(logger, GameVisibility.PUBLIC);
        String plannedId = plannedGameWith(logger);

        assertThat(listedIds(graphQlTester, "userId: " + logger.id()))
                .contains(plannedId)
                .doesNotContain(loggedId);
    }

    @Test
    void userIdList_privateLoggedGame_strangerNotListed() {
        Account logger = account("link-ul-priv-logger");
        Account stranger = account("link-ul-priv-stranger");
        String loggedId = logged(logger, GameVisibility.PRIVATE);
        String plannedId = plannedGameWith(logger);

        assertThat(listedIds(stranger.tester(), "userId: " + logger.id()))
                .contains(plannedId)
                .doesNotContain(loggedId);
    }

    @Test
    void feed_followerOfAPlayerWithVisibleHistory_seesItWithItsToken() {
        Account logger = account("link-feed-logger");
        Account follower = account("link-feed-follower");
        followUser(follower.tester(), logger.id());
        String gameId = logged(logger, GameVisibility.PUBLIC);
        String token = tokenOf(logger, gameId);

        List<Map<String, Object>> feed = feedNodes(follower, "id shareToken");

        assertThat(idsOf(feed)).containsExactly(gameId);
        assertThat(token.equals(feed.getFirst().get("shareToken"))).isTrue();
    }

    @Test
    void feed_followerOfAPlayerWithHiddenHistory_doesNotSeeIt() {
        Account logger = account("link-feed-hidden-logger");
        Account follower = account("link-feed-hidden-follower");
        followUser(follower.tester(), logger.id());
        logged(logger, GameVisibility.PUBLIC);
        setShowGameHistory(logger, false);

        assertThat(feedNodes(follower, "id")).isEmpty();
    }

    @Test
    void member_seesTheToken_strangerReadingAHiddenHistoryListGetsNothing() {
        Account logger = account("link-member-token-logger");
        Account stranger = account("link-member-token-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        setShowGameHistory(logger, false);

        String token = tokenOf(logger, gameId);
        List<Map<String, Object>> ownList = listedNodes(logger.tester(), "userId: " + logger.id());

        assertThat(token.equals(storedTokenOf(gameId))).isTrue();
        assertThat(idsOf(ownList)).containsExactly(gameId);
        assertThat(token.equals(ownList.getFirst().get("shareToken"))).isTrue();
        assertThat(listedIds(stranger.tester(), "userId: " + logger.id())).isEmpty();
    }

    @Test
    void tennisStats_byGameId_withToken() {
        Account logger = account("link-tennis-stats-logger");
        Account stranger = account("link-tennis-stats-stranger");
        String gameId = logged(logger, GameVisibility.PUBLIC);
        saveOwnStats(logger, "saveTennisStats", gameId, "aces: 3");

        assertThat(statGameIds(stranger.tester(), "tennisStats", List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(
                        stranger.tester(), "tennisStats", List.of(gameId), null, List.of(tokenOf(logger, gameId))))
                .containsExactly(gameId);
    }

    @Test
    void pickleballStats_byGameId_withToken() {
        Account logger = account("link-pickleball-stats-logger");
        Account stranger = account("link-pickleball-stats-stranger");
        String gameId = loggedPublic(logger, "{ pickleball: { format: SINGLES } }", me(), guest("Dave"));
        saveOwnStats(logger, "savePickleballStats", gameId, "aces: 3");

        assertThat(statGameIds(stranger.tester(), "pickleballStats", List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(
                        stranger.tester(), "pickleballStats", List.of(gameId), null, List.of(tokenOf(logger, gameId))))
                .containsExactly(gameId);
    }

    String logged(Account logger, GameVisibility v) {
        String gameId = logTennisSingles(logger, me(), guest("Dave"), true);
        if (v != GameVisibility.PRIVATE) {
            jdbcTemplate.update("UPDATE game SET visibility = ? WHERE id = ?", v.name(), Long.parseLong(gameId));
        }
        return gameId;
    }

    private String loggedAtTheCourt(Account logger) {
        String gameId = loggedGameId(logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(logger, me(), null),
                        side(logger, guest("Dave"), null),
                        "location: " + courtLocation("1 Logged Ln"))));
        jdbcTemplate.update("UPDATE game SET visibility = 'PUBLIC' WHERE id = ?", Long.parseLong(gameId));
        return gameId;
    }

    private String plannedAtTheCourt(Account owner) {
        return createdGameId(owner, """
                tennis: {
                  startDate: "2026-04-01T18:00:00Z",
                  metadata: { format: SINGLES },
                  visibility: PUBLIC,
                  location: %s
                }
                """.formatted(courtLocation("2 Planned Pl")));
    }

    private String plannedGameWith(Account player) {
        String gameId = createdGameId(player, """
                tennis: { startDate: "2026-04-01T18:00:00Z", metadata: { format: SINGLES }, visibility: PUBLIC }
                """);
        assertThat(mutationTypename(
                        player,
                        "addGameParticipants(input: { individuals: { gameId: %s, userIds: [%d] } })"
                                .formatted(gameId, player.id())))
                .isEqualTo("AddGameParticipantsResponse");
        return gameId;
    }

    private static String createdGameId(Account owner, String sportInput) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { %s }) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(sportInput))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static String courtLocation(String street) {
        return """
                {
                  name: "Court",
                  address: { street: "%s", city: "Test City", postalCode: "12345", country: "US" },
                  coordinates: { latitude: %s, longitude: %s }
                }
                """.formatted(street, COURT_LATITUDE, COURT_LONGITUDE);
    }

    private static void setShowGameHistory(Account account, boolean showGameHistory) {
        assertThat(mutationTypename(
                        account, "updateUserPreferences(input: { showGameHistory: %s })".formatted(showGameHistory)))
                .isEqualTo("UpdateUserPreferencesResponse");
    }

    private static List<String> listedIds(HttpGraphQlTester reader, String filter) {
        return idsOf(listed(reader, filter, "id"));
    }

    private static List<Map<String, Object>> listedNodes(HttpGraphQlTester reader, String filter) {
        return listed(reader, filter, "id shareToken");
    }

    private static List<Map<String, Object>> listed(HttpGraphQlTester reader, String filter, String selection) {
        return nodes(reader.document("""
                        query {
                          games(input: { %s }, first: 50) { edges { node { %s } } }
                        }
                        """.formatted(filter, selection))
                .execute()
                .path("games")
                .entity(MAP)
                .get());
    }

    private static List<Map<String, Object>> feedNodes(Account follower, String selection) {
        return nodes(follower.tester()
                .document("query { followingActivityFeed(first: 50) { edges { node { %s } } } }".formatted(selection))
                .execute()
                .path("followingActivityFeed")
                .entity(MAP)
                .get());
    }

    private static List<String> idsOf(List<Map<String, Object>> nodes) {
        return nodes.stream().map(node -> (String) node.get("id")).toList();
    }

    GraphQlTester.Response readGame(HttpGraphQlTester who, String id, String tokenOrNull) {
        return who.document("""
                        query($id: ID!, $token: String) {
                          game(id: $id, token: $token) {
                            id
                            origin
                            metadata { __typename ... on TennisGameMetadata { format } }
                            participants(first: 10) {
                              edges { node {
                                ... on IndividualParticipant {
                                  participant {
                                    __typename
                                    ... on User { id }
                                    ... on GuestParticipant { displayName }
                                  }
                                }
                              } }
                            }
                            media(first: 10) { edges { node { id } } }
                            viewerCan {
                              update delete start end cancel finalizeResults unfinalizeResults manageEditors
                              invite enterStats enterOwnStats join leave addParticipants addMedia moderateMedia
                            }
                          }
                        }
                        """)
                .variable("id", id)
                .variable("token", tokenOrNull)
                .execute();
    }

    private List<Answer> answerOf(HttpGraphQlTester who, String id, String tokenOrNull) {
        return answerOf(readGame(who, id, tokenOrNull));
    }

    private static List<Answer> answerOf(GraphQlTester.Response response) {
        List<Answer> answer = new ArrayList<>();
        response.errors()
                .satisfy(errors -> errors.forEach(error -> answer.add(new Answer(
                        error.getMessage(),
                        error.getParsedPath(),
                        error.getLocations().stream()
                                .map(location -> location.getLine() + ":" + location.getColumn())
                                .toList(),
                        error.getExtensions()))));
        response.path("game").valueIsNull();
        return answer;
    }

    private String plannedPrivateGame(Account owner) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES },
                            visibility: PRIVATE
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private static List<Map<String, Object>> participants(Map<String, Object> game) {
        return nodes(map(game.get("participants"))).stream()
                .map(node -> map(node.get("participant")))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> nodes(Map<String, Object> connection) {
        return ((List<Map<String, Object>>) connection.get("edges"))
                .stream().map(edge -> map(edge.get("node"))).toList();
    }
}
