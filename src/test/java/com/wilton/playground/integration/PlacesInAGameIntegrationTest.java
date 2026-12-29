package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class PlacesInAGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private LeagueGameReminderService leagueGameReminderService;

    private Account owner;
    private Account claimer;

    @BeforeEach
    void signIn() {
        owner = account("places-owner");
        claimer = account("places-claimer");
    }

    @Nested
    class AGuestWithAnAccount {

        private String gameId;
        private Sides sides;

        @BeforeEach
        void logAGameWithTheGuest() {
            gameId = loggedPublic(owner, BASKETBALL, named("Home", me(), guest("Cy")), named("Away", guest("Dee")));
            sides = sidesOf(gameId);
        }

        @Test
        void theirGame_isInTheirLists_andTheyMayOpenIt() {
            String privateGameId = logTennisSingles(owner, me(), guest("Ed"), false);
            assertThat(gameIds(claimer, "myGames: true")).isEmpty();
            assertThat(canOpen(claimer, privateGameId)).isFalse();

            rosters.giveAnAccount("Cy", claimer.id());
            rosters.giveAnAccount("Ed", claimer.id());

            assertThat(gameIds(claimer, "myGames: true")).containsExactlyInAnyOrder(gameId, privateGameId);
            assertThat(gameIds(claimer, "userId: " + claimer.id())).containsExactlyInAnyOrder(gameId, privateGameId);
            assertThat(feedIds(claimer)).containsExactlyInAnyOrder(gameId, privateGameId);
            assertThat(canOpen(claimer, privateGameId)).isTrue();
        }

        @Test
        void theirGame_isInTheFeedOfAFollower_whoSeesThatTheyPlay() {
            Account follower = account("places-follower");
            followUser(follower.tester(), claimer.id());
            assertThat(feedIds(follower)).isEmpty();

            rosters.giveAnAccount("Cy", claimer.id());

            assertThat(feedIds(follower)).containsExactly(gameId);
            assertThat(follower.tester()
                            .document("query { followingActivityFeed(first: 10) { edges { node {"
                                    + " viewerFollowingUsers { nodes { id } } } } } }")
                            .execute()
                            .path("followingActivityFeed.edges[0].node.viewerFollowingUsers.nodes[*].id")
                            .entityList(Long.class)
                            .get())
                    .containsExactly(claimer.id());
        }

        @Test
        void theGame_showsTheAccount_andNoLongerTheGuest() {
            assertThat(playersOfTheHomeTeam()).isEqualTo(Map.of("roster", ids(owner), "guests", List.of("Cy")));

            rosters.giveAnAccount("Cy", claimer.id());

            assertThat(playersOfTheHomeTeam()).isEqualTo(Map.of("roster", ids(owner, claimer), "guests", List.of()));
        }

        @Test
        void theAccount_isNotAddedToTheOtherTeam_andIsAlreadyOnItsOwn() {
            rosters.giveAnAccount("Cy", claimer.id());
            List<Map<String, Object>> before = rosters.savedSidesPlayersAndScores();

            assertThat(add(owner, sides.second(), claimer)).isEqualTo("InputError");
            assertThat(add(owner, sides.first(), claimer)).isEqualTo("AddUserToTeamInstanceResponse");

            assertThat(rosters.savedSidesPlayersAndScores()).isEqualTo(before);
        }

        @Test
        void theAccount_isNotAddedASecondTimeToSingles() {
            Sides singles = plannedSingles(owner, "tennis");
            rosters.takeOffTeam(owner.id(), singles.first());
            rosters.putGuestOnTeam("Flo", owner.id(), singles.first());
            rosters.giveAnAccount("Flo", claimer.id());
            List<Map<String, Object>> before = rosters.savedSidesPlayersAndScores();

            assertThat(mutationTypename(
                            owner,
                            "addGameParticipant(input: { individual: { gameId: %s, userId: %d } })"
                                    .formatted(singles.gameId(), claimer.id())))
                    .isEqualTo("AddGameParticipantResponse");

            assertThat(rosters.savedSidesPlayersAndScores()).isEqualTo(before);
        }

        @Test
        void aGameLoggedWithTheGuestAndTheAccount_isRefused() {
            Long guestId = rosters.guestNamed("Cy");
            rosters.giveAnAccount("Cy", claimer.id());

            assertThat(logGameRaw(owner, basketballWith(guestId(guestId), player(claimer))))
                    .containsEntry("__typename", "InputError");
            assertThat(gameIds(owner, "myGames: true")).containsExactly(gameId);
        }

        @Test
        void aGameLoggedWithTheGuest_tellsTheAccount() {
            Long guestId = rosters.guestNamed("Cy");
            rosters.giveAnAccount("Cy", claimer.id());

            String logged = logTennisSingles(owner, me(), guestId(guestId), false);

            awaitEventPublicationsDrained();
            assertThat(jdbcTemplate.queryForList(
                            "SELECT user_id FROM game_tag WHERE game_id = ?", Long.class, Long.valueOf(logged)))
                    .containsExactly(claimer.id());
        }

        @Test
        void theAccount_leavesTheGame() {
            rosters.giveAnAccount("Cy", claimer.id());

            assertThat(mutationTypename(
                            claimer,
                            "removeUserFromTeamInstance(input: { teamInstanceId: %d, userId: %d })"
                                    .formatted(sides.first(), claimer.id())))
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");

            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(owner.id());
            assertThat(gameIds(claimer, "myGames: true")).isEmpty();
        }

        @Test
        void theAccount_entersItsNumbers() {
            rosters.giveAnAccount("Cy", claimer.id());

            saveOwnStats(claimer, StatsMutation.BASKETBALL, gameId, "assists: 3");
        }
    }

    @Test
    void aGameLoggedWithOneAccountTwiceOnASide_isRefused_andWithItOnceIsNot() {
        String twice = basketballWith(named("Home", player(claimer), player(claimer)), guest("Dee"));
        String once = basketballWith(player(claimer), guest("Dee"));

        assertThat(logGameRaw(owner, twice)).containsEntry("__typename", "InputError");
        assertThat(gameIds(claimer, "myGames: true")).isEmpty();
        assertThat(logGameRaw(owner, once)).containsEntry("__typename", "LogGameResponse");
    }

    @Test
    void logGame_waitsForAnAccountThatIsJustGivenToTheGuest_andComparesAfterwards() throws Exception {
        logTennisSingles(owner, me(), guest("Cy"), false);
        Long guestId = rosters.guestNamed("Cy");
        String input = basketballWith(guestId(guestId), player(claimer));

        CompletableFuture<Map<String, Object>> logging;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager, jdbcTemplate, "guest", () -> rosters.giveAnAccount("Cy", claimer.id()))) {
            gate.hold();
            logging = CompletableFuture.supplyAsync(() -> logGameRaw(owner, input));
            gate.awaitWaiterOn("person");
        }

        assertThat(logging.get(10, TimeUnit.SECONDS)).containsEntry("__typename", "InputError");
    }

    @Test
    void anAccountThatIsJustChangingItsName_isAddedWithoutWaiting() throws Exception {
        Sides teams = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");

        try (GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbcTemplate, "account", () -> {
            jdbcTemplate.update("UPDATE playground_user SET display_name = 'New' WHERE id = ?", claimer.id());
            jdbcTemplate.update("UPDATE person SET last_modified_date = now() WHERE user_id = ?", claimer.id());
        })) {
            gate.hold();
            assertThat(CompletableFuture.supplyAsync(() -> add(owner, teams.first(), claimer))
                            .get(8, TimeUnit.SECONDS))
                    .isEqualTo("AddUserToTeamInstanceResponse");
        }
    }

    @Nested
    class InALeague {

        private LeagueTestFixtures leagues;
        private String leagueId;
        private String seasonId;
        private String homeTeamId;
        private String awayTeamId;
        private Account onBoth;
        private Account awayPlayer;

        @BeforeEach
        void twoTeamsWithACommonPlayer() {
            leagues = new LeagueTestFixtures(owner.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("Places Org"), "Places League", "PUBLIC");
            seasonId = leagues.createSeason(leagueId);
            homeTeamId = leagues.createTeam(seasonId, "Home");
            awayTeamId = leagues.createTeam(seasonId, "Away");
            onBoth = member("places-on-both");
            awayPlayer = member("places-away");
            putOnLeagueTeam(homeTeamId, onBoth);
            putOnLeagueTeam(awayTeamId, onBoth);
            putOnLeagueTeam(awayTeamId, awayPlayer);
        }

        @Test
        void aWholeBatchWithAPlayerOfBothTeams_isScheduled_eachTimeOnTheHomeSide() {
            String rows = String.join(", ", row(homeTeamId, awayTeamId), row(awayTeamId, homeTeamId));

            List<String> gameIds = owner.tester()
                    .document("""
                            mutation { createScheduledGames(input: { games: [%s] }) {
                              ... on CreateScheduledGamesBatchResponse {
                                results { result { ... on CreateScheduledGameResponse { game { id } } } }
                              }
                            } }""".formatted(rows))
                    .execute()
                    .path("createScheduledGames.results[*].result.game.id")
                    .entityList(String.class)
                    .hasSize(2)
                    .get();

            Sides first = sidesOf(gameIds.getFirst());
            assertThat(rosters.membersOfTeam(first.first())).containsExactly(onBoth.id());
            assertThat(rosters.membersOfTeam(first.second())).containsExactly(awayPlayer.id());
            Sides second = sidesOf(gameIds.getLast());
            assertThat(rosters.membersOfTeam(second.first())).containsExactlyInAnyOrder(onBoth.id(), awayPlayer.id());
            assertThat(rosters.membersOfTeam(second.second())).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void aRefreshOfEitherTeam_leavesAPlayerOfBothWhereTheyAre(boolean anOrganizerMovedThem) {
            Sides sides = sidesOf(schedule());
            Long theirs = sides.first();
            if (anOrganizerMovedThem) {
                theirs = sides.second();
                rosters.takeOffTeam(onBoth.id(), sides.first());
                assertThat(add(owner, theirs, onBoth)).isEqualTo("AddUserToTeamInstanceResponse");
            }
            Map<String, Object> place = rosters.memberRow(theirs, onBoth.id());
            Account joining = member("places-joining");
            putOnLeagueTeam(homeTeamId, joining);
            putOnLeagueTeam(awayTeamId, joining);

            refresh(sides.second());
            refresh(sides.first());

            assertThat(rosters.memberRow(theirs, onBoth.id())).isEqualTo(place);
            assertThat(rosters.sideOrNull(onBoth.id(), Long.valueOf(sides.gameId())))
                    .isEqualTo(theirs);
            assertThat(rosters.sideOrNull(joining.id(), Long.valueOf(sides.gameId())))
                    .isEqualTo(sides.second());
        }

        @Test
        void aRefresh_doesNotAddTheAccountOfAGuestASecondTime() {
            Sides sides = sidesOf(schedule());
            rosters.putGuestOnTeam("Cy", owner.id(), sides.second());
            rosters.giveAnAccount("Cy", claimer.id());
            leagues.addMember(leagueId, claimer.tester(), claimer.id());
            putOnLeagueTeam(homeTeamId, claimer);
            Map<String, Object> place = rosters.memberRow(sides.second(), claimer.id());

            refresh(sides.first());

            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(onBoth.id());
            assertThat(rosters.memberRow(sides.second(), claimer.id())).isEqualTo(place);
        }

        @Test
        void theAccountOfAGuest_isReminded() {
            Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
            String gameId = leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC", start);
            rosters.putGuestOnTeam("Cy", owner.id(), sidesOf(gameId).first());
            rosters.giveAnAccount("Cy", claimer.id());

            assertThat(leagueGameReminderService.remind(Long.valueOf(gameId), start.minus(Duration.ofMinutes(100))))
                    .isTrue();
            awaitEventPublicationsDrained();

            assertThat(jdbcTemplate.queryForList(
                            "SELECT user_id FROM notification WHERE template = 'GAME_REMINDER'", Long.class))
                    .containsExactlyInAnyOrder(onBoth.id(), awayPlayer.id(), claimer.id());
        }

        private String schedule() {
            return leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC");
        }

        private String row(String home, String away) {
            return "{ leagueId: %s, seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"%s\" }"
                    .formatted(
                            leagueId,
                            seasonId,
                            home,
                            away,
                            LeagueTestFixtures.newYorkClockTime(
                                    Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)));
        }

        private Account member(String sub) {
            Account account = account(sub);
            leagues.addMember(leagueId, account.tester(), account.id());
            return account;
        }

        private void putOnLeagueTeam(String teamId, Account member) {
            leagues.addPlayerToTeam(teamId, leagues.leaguePlayerId(leagueId, member.id()));
        }

        private void refresh(Long side) {
            assertThat(mutationTypename(
                            owner, "refreshTeamInstanceFromTeam(input: { teamInstanceId: %d })".formatted(side)))
                    .isEqualTo("RefreshTeamInstanceResponse");
        }
    }

    private Map<String, Object> playersOfTheHomeTeam() {
        GraphQlTester.Response game = owner.tester()
                .document("query { games(input: { myGames: true }) { edges { node { participants(first: 2) { edges {"
                        + " node { ... on TeamInstance { name roster { ... on User { id } } guests { displayName } }"
                        + " } } } } } } }")
                .execute();
        String home = "games.edges[*].node.participants.edges[?(@.node.name == 'Home')].node.";
        return Map.of(
                "roster",
                game.path(home + "roster[*].id").entityList(Long.class).get().stream()
                        .sorted()
                        .toList(),
                "guests",
                game.path(home + "guests[*].displayName")
                        .entityList(String.class)
                        .get());
    }

    private static List<Long> ids(Account... accounts) {
        return List.of(accounts).stream().map(Account::id).sorted().toList();
    }

    private static String add(Account caller, Long sideId, Account whom) {
        return mutationTypename(
                caller,
                "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })".formatted(sideId, whom.id()));
    }

    private String basketballWith(LogSide... players) {
        return input(
                BASKETBALL,
                yesterdayInChicago(),
                side(owner, named("Home", players[0]), null),
                side(owner, named("Away", players[1]), null),
                "");
    }

    private static List<String> gameIds(Account viewer, String filter) {
        return viewer.tester()
                .document("query { games(input: { %s }, first: 10) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static List<String> feedIds(Account viewer) {
        return viewer.tester()
                .document("query { followingActivityFeed(first: 10) { edges { node { id } } } }")
                .execute()
                .path("followingActivityFeed.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static boolean canOpen(Account viewer, String gameId) {
        Map<String, Object> data = map(
                body(viewer, "query { game(id: %s) { id } }".formatted(gameId)).get("data"));
        return data != null && data.get("game") != null;
    }
}
