package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WhoEntersAnAthletesNumbersIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String CAPTAIN = "captain";
    private static final String TEAMMATE = "teammate";
    private static final String TYPED = "Typed Teammate";
    private static final String OPPONENT = "opponent";
    private static final String OTHER_TYPED = "Typed Opponent";
    private static final Set<String> EVERYBODY = Set.of(CAPTAIN, TEAMMATE, TYPED, OPPONENT, OTHER_TYPED);

    private Account admin;
    private Account scorekeeper;
    private Account captain;
    private Account teammate;
    private Account opponent;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeId;
    private String awayId;
    private String gameId;

    @BeforeEach
    void aGameWithATypedNameOnEachTeam() {
        admin = account("athlete-numbers-admin");
        scorekeeper = account("athlete-numbers-scorekeeper");
        captain = account("athlete-numbers-captain");
        teammate = account("athlete-numbers-teammate");
        opponent = account("athlete-numbers-opponent");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Athletes Org"), "Athletes League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        awayId = leagues.createTeam(seasonId, "Away");
        for (Account member : List.of(scorekeeper, captain, teammate, opponent)) {
            leagues.addMember(leagueId, member.tester(), member.id());
        }
        leagues.changeRole(leagueId, scorekeeper.id(), "SCOREKEEPER");
        leagues.rosterAndCaptain(homeId, leagues.memberId(leagueId, captain.id()), captain.id());
        leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, teammate.id()));
        leagues.addPlayerToTeam(awayId, leagues.memberId(leagueId, opponent.id()));
        gameId = schedule();
        change(admin, RosterMutations.addGuestToTeam(gameId, leagues.sideId(gameId, "Home"), TYPED));
        change(admin, RosterMutations.addGuestToTeam(gameId, leagues.sideId(gameId, "Away"), OTHER_TYPED));
        change(admin, "startGame(input: { id: %s })".formatted(gameId));
    }

    @Test
    void whereEverybodyEntersTheirOwn_theCaptainAlsoEntersThePlayersWithoutAnAccount() {
        assertEnters(admin, EVERYBODY);
        assertEnters(scorekeeper, EVERYBODY);
        assertEnters(captain, Set.of(CAPTAIN, TYPED));
        assertEnters(teammate, Set.of(TEAMMATE));
        assertEnters(opponent, Set.of(OPPONENT));
        assertEnters(account("athlete-numbers-stranger"), Set.of());
    }

    @Test
    void whereEverybodyEntersForAll_everyPlayerDoes() {
        setLeagueMode("OPEN");

        assertEnters(captain, EVERYBODY);
        assertEnters(teammate, EVERYBODY);
    }

    @Test
    void whereOnlyOrganizersEnter_theCaptainDoesNot() {
        setLeagueMode("MANAGER_ONLY");

        assertEnters(captain, Set.of());
        assertEnters(scorekeeper, EVERYBODY);
    }

    @Test
    void aCaptainWhoDoesNotPlay_stillEntersThePlayersWithoutAnAccount() {
        rosters.sayOut(captain.id(), Long.valueOf(gameId));

        assertThat(mayEnter(captain)).containsEntry(TYPED, true).containsEntry(TEAMMATE, false);
        assertThat(enters(captain, TYPED)).isEqualTo(SAVED);
    }

    @Test
    void onceTheNameBelongsToAnAccount_theCaptainDoesNoMore() {
        Long place = placeOf(TYPED);
        rosters.giveAnAccount(TYPED, account("athlete-numbers-claimer").id());

        assertThat(outcome(saveAssists(captain.tester(), place, gameId, 3))).isEqualTo(REFUSED);
        assertThat(mayEnter(captain).values().stream().filter(may -> may)).hasSize(1);
    }

    @Test
    void onceTheResultIsConfirmed_theCaptainDoesNoMore_andTheOrganizersDo() {
        String home = leagues.sideId(gameId, "Home");
        String away = leagues.sideId(gameId, "Away");
        change(admin, LeagueTestFixtures.report(gameId, home, 3, away, 1));
        assertEnters(captain, Set.of(CAPTAIN, TYPED));
        change(admin, "confirmGameResult(input: { gameId: %s })".formatted(gameId));

        assertEnters(captain, Set.of());
        assertEnters(admin, EVERYBODY);
        assertEnters(scorekeeper, EVERYBODY);
    }

    @Test
    void severalAtOnce_areSavedOnlyWhenEachMayBeEntered() {
        assertThat(entersTogether(captain, CAPTAIN, TYPED)).isEqualTo(SAVED);
        assertThat(entersTogether(captain, CAPTAIN, TYPED, TEAMMATE)).isEqualTo(REFUSED);
        assertThat(entersTogether(captain, TYPED, OTHER_TYPED)).isEqualTo(REFUSED);
        assertThat(entersTogether(admin, CAPTAIN, OTHER_TYPED)).isEqualTo(SAVED);
    }

    @Test
    void theOwnPlace_andTheViewersOwnNumbers_giveOneAnswer() {
        for (String mode : List.of("SELF_REPORT", "OPEN", "MANAGER_ONLY")) {
            setLeagueMode(mode);
            for (Account person : List.of(captain, teammate, opponent)) {
                assertThat(mayEnter(person).get(nameOf(person)))
                        .as("%s, %s", mode, nameOf(person))
                        .isEqualTo(mayEnterTheOwn(person));
            }
        }
    }

    @Test
    void aVisitor_isAnsweredNo() {
        graphQlTester
                .document(lineUpOf(gameId))
                .execute()
                .path("game.sides[*].athletes[*].can")
                .entityList(Boolean.class)
                .hasSize(EVERYBODY.size())
                .doesNotContain(true);
    }

    @Test
    void askingForEveryAthlete_costsThreeStatementsMore_howeverManyGamesAndPlayers() {
        assertAskingForEveryAthleteCostsThreeStatementsMore(1);
        for (int more = 0; more < 3; more++) {
            String another = schedule();
            change(
                    admin,
                    RosterMutations.addGuestToTeam(another, leagues.sideId(another, "Home"), "Typed Number " + more));
        }

        assertAskingForEveryAthleteCostsThreeStatementsMore(4);
    }

    private void assertAskingForEveryAthleteCostsThreeStatementsMore(int games) {
        Statements without = listOfLineUps(games, "id");
        Statements with = listOfLineUps(games, "id can(action: ENTER_STATS)");
        assertThat(with.count() - without.count())
                .as("without: %s%nwith: %s", without, with)
                .isEqualTo(3);
    }

    private Statements listOfLineUps(int games, String ofAnAthlete) {
        return StatementCounter.preparedStatements(() -> captain.tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { games(first: 10) { edges { node {
                          can(action: ENTER_STATS) sides { athletes { %s } }
                        } } } } } }
                        """.formatted(leagueId, seasonId, ofAnAthlete))
                .execute()
                .path("league.season.games.edges[*].node.can")
                .entityList(Boolean.class)
                .hasSize(games));
    }

    private void assertEnters(Account person, Set<String> expected) {
        Map<String, Boolean> answers = mayEnter(person);
        assertThat(answers).containsOnlyKeys(EVERYBODY);
        assertThat(EVERYBODY.stream().filter(answers::get))
                .as("the button")
                .containsExactlyInAnyOrderElementsOf(expected);
        assertThat(EVERYBODY.stream().filter(name -> enters(person, name).equals(SAVED)))
                .as("the save")
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    private Map<String, Boolean> mayEnter(Account viewer) {
        Map<String, Boolean> answers = new TreeMap<>();
        for (Map<String, Object> side :
                listOf(field(body(viewer, lineUpOf(gameId)), "game").get("sides"))) {
            for (Map<String, Object> athlete : listOf(side.get("athletes"))) {
                answers.put(nameOf(Long.valueOf((String) athlete.get("id"))), (boolean) athlete.get("can"));
            }
        }
        return answers;
    }

    private boolean mayEnterTheOwn(Account viewer) {
        return (boolean)
                field(body(viewer, "{ game(id: %s) { can(action: ENTER_OWN_STATS) } }".formatted(gameId)), "game")
                        .get("can");
    }

    private static String lineUpOf(String gameId) {
        return "{ game(id: %s) { sides { athletes { id can(action: ENTER_STATS) } } } }".formatted(gameId);
    }

    private String enters(Account saver, String name) {
        return outcome(saveAssists(saver.tester(), placeOf(name), gameId, 3));
    }

    private String entersTogether(Account saver, String... names) {
        String[] rows = List.of(names).stream()
                .map(name -> row(placeOf(name), "assists: 4"))
                .toArray(String[]::new);
        return outcome(save(saver.tester(), StatsMutation.BASKETBALL, gameId, "id assists", rows));
    }

    private Long placeOf(String name) {
        return switch (name) {
            case CAPTAIN -> rosters.placeOf(gameId, captain.id());
            case TEAMMATE -> rosters.placeOf(gameId, teammate.id());
            case OPPONENT -> rosters.placeOf(gameId, opponent.id());
            default ->
                jdbcTemplate.queryForObject(
                        "SELECT a.id FROM game_athlete a JOIN person p ON p.id = a.person_id"
                                + " WHERE a.game_id = ? AND p.name = ?",
                        Long.class,
                        Long.valueOf(gameId),
                        name);
        };
    }

    private String nameOf(Account person) {
        return person.equals(captain) ? CAPTAIN : person.equals(teammate) ? TEAMMATE : OPPONENT;
    }

    private String nameOf(Long placeId) {
        return jdbcTemplate.queryForObject(
                "SELECT CASE p.user_id WHEN ? THEN '" + CAPTAIN + "' WHEN ? THEN '" + TEAMMATE + "' WHEN ? THEN '"
                        + OPPONENT + "' ELSE coalesce(p.name, 'claimed') END"
                        + " FROM game_athlete a JOIN person p ON p.id = a.person_id WHERE a.id = ?",
                String.class,
                captain.id(),
                teammate.id(),
                opponent.id(),
                placeId);
    }

    private void setLeagueMode(String mode) {
        change(admin, "updateLeague(input: { leagueId: %s, statEntryMode: %s })".formatted(leagueId, mode));
    }

    private String schedule() {
        return leagues.scheduleGame(seasonId, homeId, awayId, "PUBLIC");
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
