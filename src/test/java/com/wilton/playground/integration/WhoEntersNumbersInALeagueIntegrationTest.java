package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WhoEntersNumbersInALeagueIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account admin;
    private Account player;
    private Account teammate;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeId;
    private String awayId;
    private String gameId;

    @BeforeEach
    void aGameOfTheLeagueIsPlayed() {
        admin = account("numbers-admin");
        player = account("numbers-player");
        teammate = account("numbers-teammate");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Numbers Org"), "Numbers League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        awayId = leagues.createTeam(seasonId, "Away");
        for (Account member : List.of(player, teammate)) {
            leagues.addMember(leagueId, member.tester(), member.id());
            leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, member.id()));
        }
        gameId = schedule();
        change(admin, "startGame(input: { id: %s })".formatted(gameId));
    }

    @Test
    void inANewLeague_aPlayerEntersTheirOwnNumbers_andNobodyElses() {
        assertThat(leagueMode()).isEqualTo("SELF_REPORT");
        assertThat(modeOf(gameId)).isEqualTo("SELF_REPORT");
        assertPlayerMayEnter(gameId, true, false);
        assertThat(entersFor(admin, teammate, gameId)).isEqualTo(SAVED);
    }

    @Test
    void theLeaguesChoice_countsAtOnceForGamesThatAreAlreadyPublished() {
        setLeagueMode("MANAGER_ONLY");

        assertThat(leagueMode()).isEqualTo("MANAGER_ONLY");
        assertThat(modeOf(gameId)).isEqualTo("MANAGER_ONLY");
        assertPlayerMayEnter(gameId, false, false);
        assertThat(entersFor(admin, teammate, gameId)).isEqualTo(SAVED);

        setLeagueMode("OPEN");

        assertPlayerMayEnter(gameId, true, true);
    }

    @Test
    void onlyAnAdminChoosesIt() {
        assertRefused(player, "updateLeague(input: { leagueId: %s, statEntryMode: OPEN })".formatted(leagueId));

        assertThat(leagueMode()).isEqualTo("SELF_REPORT");
    }

    @Test
    void aSingleGameOfALeagueHasNoChoiceOfItsOwn() {
        String choice = "updateGame(input: { id: %s, statEntryMode: OPEN })";

        assertThat(mutationTypename(admin, choice.formatted(gameId))).isEqualTo("InputError");
        assertThat(modeOf(gameId)).isEqualTo("SELF_REPORT");

        String pickup = createBasketballGame();
        change(admin, "updateGame(input: { id: %s, statEntryMode: SELF_REPORT })".formatted(pickup));
        assertThat(modeOf(pickup)).isEqualTo("SELF_REPORT");
        change(admin, choice.formatted(pickup));
        assertThat(modeOf(pickup)).isEqualTo("OPEN");
    }

    @Test
    void aGroupsGame_keepsItsOwnChoice() {
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupGame = groups.firstGameOwnedBy(admin.id(), groups.createGameSeries(groups.createGroup("Numbers")));

        setLeagueMode("MANAGER_ONLY");

        assertThat(modeOf(groupGame)).isEqualTo("OPEN");
        change(admin, "updateGame(input: { id: %s, statEntryMode: MANAGER_ONLY })".formatted(groupGame));
        assertThat(modeOf(groupGame)).isEqualTo("MANAGER_ONLY");
    }

    @Test
    void whoEntersNumbers_costsAListNothingMoreForMoreGames() {
        Statements one = listOfGames(1);
        for (int game = 0; game < 4; game++) {
            schedule();
        }
        Statements five = listOfGames(5);

        assertThat(five.count()).as("%s", five).isEqualTo(one.count());
    }

    private Statements listOfGames(int expected) {
        return StatementCounter.preparedStatements(() -> {
            Map<String, Object> league = field(body(player, """
                            { league(idOrSlug: %s) { season(id: %s) { games(first: 10) { edges { node {
                              statEntryMode
                            } } } } } }
                            """.formatted(leagueId, seasonId)), "league");
            List<Map<String, Object>> edges =
                    listOf(map(map(league.get("season")).get("games")).get("edges"));
            assertThat(edges)
                    .hasSize(expected)
                    .allSatisfy(
                            edge -> assertThat(map(edge.get("node"))).containsEntry("statEntryMode", "SELF_REPORT"));
        });
    }

    private void assertPlayerMayEnter(String gameId, boolean own, boolean anyones) {
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(can(player, "ENTER_OWN_STATS")).as("own: can").isEqualTo(own);
            softly.assertThat(can(player, "ENTER_STATS")).as("anyone's: can").isEqualTo(anyones);
            softly.assertThat(entersFor(player, player, gameId)).as("own: save").isEqualTo(own ? SAVED : REFUSED);
            softly.assertThat(entersFor(player, teammate, gameId))
                    .as("anyone's: save")
                    .isEqualTo(anyones ? SAVED : REFUSED);
        });
    }

    private String entersFor(Account saver, Account athlete, String gameId) {
        return outcome(saveAssists(saver.tester(), rosters.placeOf(gameId, athlete.id()), gameId, 3));
    }

    private boolean can(Account person, String action) {
        return (boolean) field(body(person, "{ game(id: %s) { can(action: %s) } }".formatted(gameId, action)), "game")
                .get("can");
    }

    private Object modeOf(String gameId) {
        return field(body(admin, "{ game(id: %s) { statEntryMode } }".formatted(gameId)), "game")
                .get("statEntryMode");
    }

    private Object leagueMode() {
        return field(body(player, "{ league(idOrSlug: %s) { statEntryMode } }".formatted(leagueId)), "league")
                .get("statEntryMode");
    }

    private void setLeagueMode(String mode) {
        change(admin, "updateLeague(input: { leagueId: %s, statEntryMode: %s })".formatted(leagueId, mode));
    }

    private String schedule() {
        return leagues.scheduleGame(seasonId, homeId, awayId, "PUBLIC");
    }

    private String createBasketballGame() {
        Map<String, Object> created = mutation(
                admin,
                "createGame(input: { sport: { basketball: { format: FIVE_ON_FIVE } }, requestId: \"%s\","
                                .formatted(UUID.randomUUID())
                        + " localStart: \"2099-05-01T18:00:00\", timeZone: \"UTC\" })",
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
