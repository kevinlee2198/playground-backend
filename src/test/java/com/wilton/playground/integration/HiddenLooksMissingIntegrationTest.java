package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.security.ShareTokens;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;

class HiddenLooksMissingIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NEVER_EXISTED = "999999999";
    private static final String STRANGER = "hidden-stranger";

    private Account owner;
    private Account stranger;

    @BeforeEach
    void createPeople() {
        owner = account("hidden-owner");
        stranger = account(STRANGER);
    }

    @Test
    void aGameThePersonMayNotSee_isAnsweredLikeOneThatNeverExisted() {
        String privateGame = privateGame();
        String gameByLink = gameByLink();
        String deletedGame = deletedGame();
        String gameOfAClosedLeague = publicGameOfAClosedLeague();

        for (HttpGraphQlTester reader : List.of(stranger.tester(), graphQlTester)) {
            Map<String, Object> missing = answer(reader, gameQuery(NEVER_EXISTED));

            assertThat(map(missing.get("data"))).containsOnlyKeys("game").containsEntry("game", null);
            assertThat(listOf(missing.get("errors")))
                    .singleElement()
                    .satisfies(error -> assertThat(error)
                            .containsEntry("message", "Not found")
                            .containsEntry("path", List.of("game"))
                            .containsEntry("extensions", Map.of("classification", "NOT_FOUND")));
            assertThat(answer(reader, gameQuery(privateGame))).isEqualTo(missing);
            assertThat(answer(reader, gameQuery(gameByLink))).isEqualTo(missing);
            assertThat(answer(reader, gameQuery(gameByLink, ShareTokens.newToken())))
                    .isEqualTo(missing);
            assertThat(answer(reader, gameQuery(deletedGame))).isEqualTo(missing);
            assertThat(answer(reader, gameQuery(gameOfAClosedLeague))).isEqualTo(missing);
        }
        for (String id : List.of(privateGame, gameByLink, gameOfAClosedLeague)) {
            assertThat(answer(owner.tester(), gameQuery(id)))
                    .isEqualTo(Map.of("data", Map.of("game", Map.of("id", id))));
        }
    }

    @Test
    void theLiveEventsOfAGameThePersonMayNotSee_areRefusedLikeThoseOfOneThatNeverExisted() {
        List<String> hidden = List.of(privateGame(), gameByLink(), deletedGame(), publicGameOfAClosedLeague());

        for (WebSocketGraphQlTester listener : List.of(authenticatedWsTester(STRANGER), unauthenticatedWsTester())) {
            Map<String, Object> missing = refusalOfLiveEvents(listener, NEVER_EXISTED);

            assertThat(hidden)
                    .allSatisfy(
                            id -> assertThat(refusalOfLiveEvents(listener, id)).isEqualTo(missing));
        }
    }

    @Test
    void whateverThePersonAsksForInAGameTheyMayNotSee_isRefusedLikeInOneThatNeverExisted() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String season = leagues.createSeason(
                leagues.createLeague(leagues.createOrganization("Hidden Org"), "Open League", "PUBLIC"));
        String gameId = leagues.scheduleGame(
                season, leagues.createTeam(season, "Reds"), leagues.createTeam(season, "Blues"), "PRIVATE");
        String sideId = leagues.sideId(gameId, "Reds");

        SoftAssertions softly = new SoftAssertions();
        for (String call : callsOnAGame()) {
            Map<String, Object> hidden = answer(stranger.tester(), call.formatted(gameId, sideId, stranger.id()));
            Map<String, Object> missing =
                    answer(stranger.tester(), call.formatted(NEVER_EXISTED, NEVER_EXISTED, stranger.id()));

            softly.assertThat(missing).as(call).doesNotContainKey("errors");
            softly.assertThat(hidden).as(call).isEqualTo(missing);
        }
        softly.assertAll();
    }

    @Test
    void aLeagueOrAGroupThePersonMayNotSee_isAnsweredLikeOneThatNeverExisted() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Hidden Org"), "Hidden League", "UNLISTED");
        String groupId = new GroupTestFixtures(owner.tester()).createGroup("Hidden Group");

        for (HttpGraphQlTester reader : List.of(stranger.tester(), graphQlTester)) {
            assertThat(answer(reader, leagueQuery(leagueId))).isEqualTo(answer(reader, leagueQuery(NEVER_EXISTED)));
            assertThat(answer(reader, groupQuery(groupId))).isEqualTo(answer(reader, groupQuery(NEVER_EXISTED)));
        }
        assertThat(answer(owner.tester(), leagueQuery(leagueId)))
                .isEqualTo(Map.of("data", Map.of("league", Map.of("id", leagueId))));
        assertThat(answer(owner.tester(), groupQuery(groupId)))
                .isEqualTo(Map.of("data", Map.of("group", Map.of("id", groupId))));
    }

    private static List<String> callsOnAGame() {
        String game = "%1$s";
        String side = "%2$s";
        String person = "%3$s";
        String url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        return List.of(
                change("updateGame(input: { id: %1$s, description: \"Later\" })"),
                change("deleteGame(input: { id: %1$s })"),
                change("startGame(input: { id: %1$s })"),
                change("endGame(input: { id: %1$s })"),
                change("finalizeGameResults(input: { id: %1$s })"),
                change("unfinalizeGameResults(input: { id: %1$s })"),
                change("cancelGame(input: { gameId: %1$s })"),
                change("addGameEditor(input: { gameId: %1$s, userId: %3$s })"),
                change("removeGameEditor(input: { gameId: %1$s, userId: %3$s })"),
                change("transferGameOwnership(input: { gameId: %1$s, userId: %3$s })"),
                change("sendGameInvitations(input: { gameId: %1$s, userIds: [%3$s] })"),
                change("saveGameScore(input: { gameId: %1$s, sides: ["
                        + "{ sideId: %2$s, score: { points: 1 } }, { sideId: 1, score: { points: 2 } }] })"),
                change(RosterMutations.addSide(game, "Greens")),
                change(RosterMutations.addToTeam(game, side, person)),
                change(RosterMutations.addGuestToTeam(game, side, "Dave")),
                change(RosterMutations.moveAthlete(1, side)),
                change(RosterMutations.removeAthletes(game, 1)),
                change(RosterMutations.removeSide(side)),
                change(StatsTestClient.call(StatsMutation.BASKETBALL, game, StatsTestClient.row(person, "assists: 1"))),
                change("addGameMediaLink(input: { gameId: %1$s, url: \"" + url + "\" })"),
                "{ resolveUrl(input: { gameId: %1$s, url: \"" + url + "\" }) { __typename ... on Error { message } } }",
                change("requestUpload(input: { mimeType: \"image/png\", size: 1024,"
                        + " context: { gameMedia: { gameId: %1$s } } })"),
                change(LeagueTestFixtures.reportIssue(game, "OTHER", "Late")),
                change(LeagueTestFixtures.reportIssue(game, "TEAM_CANNOT_PLAY", "Late")),
                change("reportGameResult(input: { gameId: %1$s, totals: [{ sideId: %2$s, total: 1 }] })"),
                change("confirmGameResult(input: { gameId: %1$s, totals: [{ sideId: %2$s, total: 1 }] })"),
                change(LeagueTestFixtures.dispute(game)),
                change(LeagueTestFixtures.withdraw(game)),
                change(LeagueTestFixtures.reopen(game)),
                change(LeagueTestFixtures.forfeit(game, side)),
                change("recordGameWithoutScore(input: { gameId: %1$s, winnerSideId: %2$s })"));
    }

    private static String change(String call) {
        return "mutation { " + call + " { __typename ... on Error { message } } }";
    }

    private static String gameQuery(String id) {
        return "{ game(id: %s) { id } }".formatted(id);
    }

    private static String gameQuery(String id, String token) {
        return "{ game(id: %s, token: \"%s\") { id } }".formatted(id, token);
    }

    private static String leagueQuery(String id) {
        return "{ league(idOrSlug: \"%s\") { id } }".formatted(id);
    }

    private static String groupQuery(String id) {
        return "{ group(id: %s) { id } }".formatted(id);
    }

    private String privateGame() {
        return plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PRIVATE")
                .gameId();
    }

    private String gameByLink() {
        return logTennisSingles(owner, me(), guest("Dave"), false, GameVisibility.LINK);
    }

    private String publicGameOfAClosedLeague() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String season = leagues.createSeason(leagues.createLeague(null, "Closed League", "UNLISTED"));
        return leagues.scheduleGame(
                season, leagues.createTeam(season, "Reds"), leagues.createTeam(season, "Blues"), "PUBLIC");
    }

    private String deletedGame() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("DeleteGameResponse");
        return gameId;
    }

    private static Map<String, Object> refusalOfLiveEvents(WebSocketGraphQlTester listener, String gameId) {
        try (GameEventFeed feed = new GameEventFeed(listener, gameId, "")) {
            return GameEventFeed.errorWithoutReference(feed.failure());
        }
    }

    private static Map<String, Object> answer(HttpGraphQlTester reader, String document) {
        Map<String, Object> answer = new HashMap<>(
                reader.document(document).execute().returnResponse().toMap());
        answer.computeIfPresent(
                "errors",
                (_, errors) -> listOf(errors).stream()
                        .map(HiddenLooksMissingIntegrationTest::withoutReference)
                        .toList());
        return answer;
    }

    private static Map<String, Object> withoutReference(Map<String, Object> error) {
        Map<String, Object> rest = new HashMap<>(error);
        rest.put("extensions", extensionsWithoutReference(map(error.get("extensions"))));
        return rest;
    }
}
