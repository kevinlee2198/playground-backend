package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

class LeagueGameResultIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;
    private static final String OWNER_SUB = "league-result-owner";

    private HttpGraphQlTester owner;
    private String leagueId;
    private String gameId;
    private String reds;
    private String blues;

    @BeforeEach
    void aLeagueOfThreeTeams_andAGameOfTwo() {
        owner = authenticatedTester(OWNER_SUB);
        provisionUser(owner);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner);
        leagueId = fixtures.createLeague(fixtures.createOrganization("Standings Org"), "Standings League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.createTeam(seasonId, "Greens");
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        reds = fixtures.sideId(gameId, "Reds");
        blues = fixtures.sideId(gameId, "Blues");
    }

    @Test
    void aCorrection_changesTheStandings_toATieToo() {
        setTheScore(3, 1);
        assertThat(standings()).containsExactly("Reds:1:1:0:0:1:1.0", "Blues:2:0:1:0:1:0.0", "Greens:3:0:0:0:0:null");

        setTheScore(0, 1);
        assertThat(standings()).containsExactly("Blues:1:1:0:0:1:1.0", "Reds:2:0:1:0:1:0.0", "Greens:3:0:0:0:0:null");

        setTheScore(1, 1);
        assertThat(standings()).containsExactly("Blues:1:0:0:1:1:0.5", "Reds:1:0:0:1:1:0.5", "Greens:3:0:0:0:0:null");

        setTheScore(2, 1);
        assertThat(standings()).containsExactly("Reds:1:1:0:0:1:1.0", "Blues:2:0:1:0:1:0.0", "Greens:3:0:0:0:0:null");
    }

    @Test
    void aTieWhileItIsPlayed_isSaved() {
        MemberTestFixtures.does(owner, "startGame(input: { id: %s })".formatted(gameId));

        assertThat(savePoints(owner, gameId, reds, 2, blues, 2)).isEqualTo("SaveGameScoreResponse");

        assertThat(rosters.pointsOfTeams(Long.valueOf(reds), Long.valueOf(blues)))
                .containsExactly(2, 2);
    }

    @Test
    void aCorrection_isPushedWithTheTeamThatWonNow() throws InterruptedException {
        setTheScore(3, 1);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(OWNER_SUB)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            ... on GameChangedEvent { game { winnerSide { id } } }
                          }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            setTheScore(0, 1);
            assertThat(pushedWinner(pushes)).as("push 1").isEqualTo(blues);

            setTheScore(5, 1);
            assertThat(pushedWinner(pushes)).as("push 2").isEqualTo(reds);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void theGamesOfASeason_areFilteredByTheirStatus() {
        assertThat(gamesOfTheSeason("sort: SCHEDULED_AT_ASC")).containsExactly(gameId);
        assertThat(gamesOfTheSeason("filter: { statuses: [COMPLETE] }")).isEmpty();
    }

    private void setTheScore(int redsTotal, int bluesTotal) {
        MemberTestFixtures.does(owner, LeagueTestFixtures.report(gameId, reds, redsTotal, blues, bluesTotal));
    }

    private List<String> gamesOfTheSeason(String narrowed) {
        return owner.document("""
                        query { league(idOrSlug: "%s") { currentSeason {
                          games(first: 10, %s) { edges { node { id } } }
                        } } }
                        """.formatted(leagueId, narrowed))
                .execute()
                .path("league.currentSeason.games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private List<String> standings() {
        return owner
                .document("""
                        query { league(idOrSlug: "%s") { currentSeason { tables { rows {
                          rank team { name } wins losses ties gamesPlayed winPct
                        } } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.tables[0].rows")
                .entityList(Map.class)
                .get()
                .stream()
                .map(row -> "%s:%s:%s:%s:%s:%s:%s"
                        .formatted(
                                ((Map<?, ?>) row.get("team")).get("name"),
                                row.get("rank"),
                                row.get("wins"),
                                row.get("losses"),
                                row.get("ties"),
                                row.get("gamesPlayed"),
                                row.get("winPct")))
                .toList();
    }

    private static String pushedWinner(BlockingQueue<GraphQlTester.Response> pushes) throws InterruptedException {
        GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        return push.path("gameEvents.game.winnerSide.id").entity(String.class).get();
    }
}
