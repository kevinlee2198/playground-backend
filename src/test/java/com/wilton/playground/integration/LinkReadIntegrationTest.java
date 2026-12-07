package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.security.ShareTokens;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class LinkReadIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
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

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

        List<Answer> answer = answerOf(stranger.tester(), gameId, tokenOf(logger, gameId));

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

    String logged(Account logger, GameVisibility v) {
        String gameId = logTennisSingles(logger, me(), guest("Dave"), true);
        if (v != GameVisibility.PRIVATE) {
            jdbcTemplate.update("UPDATE game SET visibility = ? WHERE id = ?", v.name(), Long.parseLong(gameId));
        }
        return gameId;
    }

    String tokenOf(Account member, String gameId) {
        String token = jdbcTemplate.queryForObject(
                "SELECT share_token FROM game WHERE id = ?", String.class, Long.parseLong(gameId));
        assertThat(token).isNotNull();
        return token;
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
