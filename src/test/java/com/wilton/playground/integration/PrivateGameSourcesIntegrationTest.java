package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class PrivateGameSourcesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account admin;
    private Account player;
    private Account member;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String homeId;
    private String publicGame;
    private String privateGame;

    @BeforeEach
    void scheduleAPublicAndAPrivateGame() {
        admin = account("game-sources-admin");
        player = account("game-sources-player");
        member = account("game-sources-member");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Game Sources"), "Open", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        String awayId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, player.tester(), player.id());
        leagues.addMember(leagueId, member.tester(), member.id());
        leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, player.id()));
        publicGame = leagues.scheduleGame(seasonId, homeId, awayId, "PUBLIC");
        privateGame = leagues.scheduleGame(seasonId, homeId, awayId, "PRIVATE");
    }

    @Test
    void discover_leavesThePrivateGameOut_forThePeopleInItToo() {
        for (HttpGraphQlTester reader : List.of(graphQlTester, member.tester(), player.tester(), admin.tester())) {
            assertThat(listedGames(reader, "sportType: BASKETBALL").equals(List.of(publicGame)))
                    .isTrue();
        }
    }

    @Test
    void aPersonsGames_holdThePrivateGameOnlyForTheLeague() {
        String filter = "userId: " + player.id();

        assertThat(listedGames(graphQlTester, filter).equals(List.of(publicGame)))
                .isTrue();
        for (HttpGraphQlTester reader : List.of(member.tester(), player.tester())) {
            assertThat(listedGames(reader, filter).equals(List.of(publicGame, privateGame)))
                    .isTrue();
        }
    }

    @Test
    void theLeaguesCalendar_holdsThePrivateGameOnlyForThoseWhoMayOpenIt() {
        assertCalendar(leagueFeedPath(graphQlTester, leagueId), false);

        assertThat(mutationTypename(
                        admin, "updateLeague(input: { leagueId: %s, visibility: UNLISTED })".formatted(leagueId)))
                .isEqualTo("UpdateLeagueResponse");

        assertCalendar(leagueFeedPath(member.tester(), leagueId), true);
        assertCalendar(leagueFeedPath(player.tester(), leagueId), true);
        assertCalendar(leagueFeedPath(admin.tester(), leagueId), true);
    }

    @Test
    void aLeagueNotification_losesThePrivateGameOnceItsReaderIsOutOfTheLeague() {
        awaitNotificationCount(player.tester(), 4);
        assertThat(scheduledGames().containsAll(List.of(publicGame, privateGame)))
                .isTrue();

        assertThat(mutationTypename(player, RosterMutations.sayCannot(privateGame)))
                .isEqualTo(RosterMutations.ANSWERED);
        assertThat(scheduledGames().contains(privateGame)).isTrue();
        leagues.removePlayerFromTeam(homeId, leagues.memberId(leagueId, player.id()));
        assertThat(mutationTypename(admin, RosterMutations.refreshSide(leagues.sideId(privateGame, "Home"))))
                .isEqualTo("RefreshSideResponse");
        assertThat(scheduledGames().contains(privateGame)).isTrue();
        leagues.removeMember(leagueId, player.id());

        List<String> shown = scheduledGames();
        assertThat(shown.contains(publicGame)).isTrue();
        assertThat(shown.contains(privateGame)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "updateGame(input: { id: %s, description: \"x\" })",
                "startGame(input: { id: %s })",
                "endGame(input: { id: %s })",
                "finalizeGameResults(input: { id: %s })",
                "unfinalizeGameResults(input: { id: %s })",
                "cancelGame(input: { gameId: %s })",
                "confirmGameResult(input: { gameId: %s, totals: [] })",
                "disputeGameResult(input: { gameId: %s })",
                "withdrawGameResult(input: { gameId: %s })",
                "reopenGameResult(input: { gameId: %s, reason: \"x\" })",
                "recordGameWithoutScore(input: { gameId: %s })"
            })
    void aMutationByAMemberWhoIsNotInTheGame_doesNotAnswerWithIt(String mutation) {
        assertThat(mutationTypename(member, mutation.formatted(privateGame))).endsWith("Error");
    }

    private static List<String> listedGames(HttpGraphQlTester reader, String filter) {
        return reader.document("query { games(input: { %s }, first: 10) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private void assertCalendar(String path, boolean holdsThePrivateGame) {
        String calendar = http("GET", path).body();
        assertThat(calendar.contains("/game/" + publicGame + "\r\n")).isTrue();
        assertThat(calendar.contains("/game/" + privateGame + "\r\n")).isEqualTo(holdsThePrivateGame);
    }

    private List<String> scheduledGames() {
        List<Map<String, Object>> notifications = player.tester()
                .document("""
                        query { notifications(first: 10) { edges { node {
                          __typename ... on GameScheduledNotification { game { id } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get();
        return notifications.stream()
                .filter(notification -> notification.get("game") != null)
                .map(notification -> (String) map(notification.get("game")).get("id"))
                .toList();
    }
}
