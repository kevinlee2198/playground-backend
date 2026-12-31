package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WhoSettlesAResultIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REPORT = "REPORT_RESULT";
    private static final String CONFIRM = "CONFIRM_RESULT";
    private static final String DISPUTE = "DISPUTE_RESULT";
    private static final String REOPEN = "REOPEN_RESULT";
    private static final String FORFEIT = "FORFEIT";

    private enum Person {
        ORGANIZATION_ADMIN,
        LEAGUE_ADMIN,
        ADMIN_WHO_PLAYS_FOR_THE_REDS,
        REDS_CAPTAIN,
        REDS_PLAYER,
        BLUES_CAPTAIN,
        BLUES_PLAYER,
        PLAYER_OF_BOTH,
        LEAGUE_MEMBER,
        STAND_IN,
        OWNER_BY_NAME,
        EDITOR_BY_NAME,
        STRANGER
    }

    private static final Set<Person> ADMINS =
            EnumSet.of(Person.ORGANIZATION_ADMIN, Person.LEAGUE_ADMIN, Person.ADMIN_WHO_PLAYS_FOR_THE_REDS);

    private final Map<Person, Account> people = new EnumMap<>(Person.class);
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;
    private String gameId;
    private String redsSideId;
    private String bluesSideId;

    @BeforeEach
    void aGameOfTheRedsAndTheBlues() {
        people.clear();
        for (Person person : Person.values()) {
            people.put(person, account("settles-" + person.name().toLowerCase().replace('_', '-')));
        }
        leagues = new LeagueTestFixtures(of(Person.ORGANIZATION_ADMIN).tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Settle Org"), "Settle League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        redsId = leagues.createTeam(seasonId, "Reds");
        bluesId = leagues.createTeam(seasonId, "Blues");
        for (Person person : EnumSet.complementOf(
                EnumSet.of(Person.ORGANIZATION_ADMIN, Person.STRANGER, Person.OWNER_BY_NAME, Person.EDITOR_BY_NAME))) {
            leagues.addMember(leagueId, of(person).tester(), of(person).id());
        }
        makeAdmin(Person.LEAGUE_ADMIN);
        makeAdmin(Person.ADMIN_WHO_PLAYS_FOR_THE_REDS);
        captains(Person.REDS_CAPTAIN, redsId);
        captains(Person.BLUES_CAPTAIN, bluesId);
        playsFor(Person.REDS_PLAYER, redsId);
        playsFor(Person.ADMIN_WHO_PLAYS_FOR_THE_REDS, redsId);
        playsFor(Person.BLUES_PLAYER, bluesId);
        playsFor(Person.PLAYER_OF_BOTH, redsId);

        gameId = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        playsFor(Person.PLAYER_OF_BOTH, bluesId);
        redsSideId = leagues.sideId(gameId, "Reds");
        bluesSideId = leagues.sideId(gameId, "Blues");
        change(
                of(Person.ORGANIZATION_ADMIN),
                RosterMutations.addToTeam(
                        gameId, redsSideId, of(Person.STAND_IN).id()));
        GameRolesByHand.makeOwner(jdbcTemplate, gameId, of(Person.OWNER_BY_NAME).id());
        GameRolesByHand.makeEditor(
                jdbcTemplate, gameId, of(Person.EDITOR_BY_NAME).id());
    }

    @Test
    void bothTeamsAndTheAdminsReport() {
        assertOnly(
                with(
                        ADMINS,
                        Person.REDS_CAPTAIN,
                        Person.REDS_PLAYER,
                        Person.BLUES_CAPTAIN,
                        Person.BLUES_PLAYER,
                        Person.PLAYER_OF_BOTH),
                REPORT,
                report(),
                () -> {});
    }

    @Test
    void theOtherCaptainAndEveryAdminConfirm() {
        assertOnly(with(ADMINS, Person.BLUES_CAPTAIN), CONFIRM, confirm(), () -> reportedBy(Person.REDS_CAPTAIN));
    }

    @Test
    void reportedByAPlayerOfBothTeams_onlyAnAdminConfirms() {
        assertOnly(ADMINS, CONFIRM, confirm(), () -> reportedBy(Person.PLAYER_OF_BOTH));
    }

    @Test
    void reportedByAnAdminWhoPlays_everyAdminConfirms_andTheOtherCaptain() {
        assertOnly(
                with(ADMINS, Person.BLUES_CAPTAIN),
                CONFIRM,
                confirm(),
                () -> reportedBy(Person.ADMIN_WHO_PLAYS_FOR_THE_REDS));
    }

    @Test
    void reportedByAnAdminOfNeitherTeam_eitherCaptainConfirms() {
        assertOnly(
                with(ADMINS, Person.REDS_CAPTAIN, Person.BLUES_CAPTAIN),
                CONFIRM,
                confirm(),
                () -> reportedBy(Person.LEAGUE_ADMIN));
    }

    @Test
    void bothCaptainsAndEveryAdminDispute() {
        assertOnly(
                with(ADMINS, Person.REDS_CAPTAIN, Person.BLUES_CAPTAIN),
                DISPUTE,
                "disputeGameResult(input: { gameId: %s })".formatted(gameId),
                () -> reportedBy(Person.REDS_CAPTAIN));
    }

    @Test
    void everyAdminReopens_andNobodyElse() {
        assertOnly(ADMINS, REOPEN, "voidGameResult(input: { gameId: %s, reason: \"Wrong\" })".formatted(gameId), () -> {
            reportedBy(Person.REDS_CAPTAIN);
            change(of(Person.LEAGUE_ADMIN), confirm());
        });
    }

    @Test
    void everyAdminForfeits_andNobodyElse() {
        assertOnly(ADMINS, FORFEIT, forfeit(), () -> {});
    }

    @Test
    void whoCaptainsBothTeams_reportsAndDisputes_butNeverConfirms() {
        captains(Person.REDS_CAPTAIN, bluesId);

        assertAnswer(Person.REDS_CAPTAIN, REPORT, report(), true);
        assertAnswer(Person.REDS_CAPTAIN, CONFIRM, confirm(), false);
        assertAnswer(Person.REDS_CAPTAIN, DISPUTE, "disputeGameResult(input: { gameId: %s })".formatted(gameId), true);
        reportedBy(Person.BLUES_PLAYER);
        assertAnswer(Person.REDS_CAPTAIN, CONFIRM, confirm(), false);
    }

    @Test
    void aCaptainWhoCannotCome_reports_andConfirms() {
        rosters.startIn(gameId, Duration.ofDays(1));
        for (Person captain : List.of(Person.REDS_CAPTAIN, Person.BLUES_CAPTAIN)) {
            change(of(captain), RosterMutations.sayCannot(gameId));
        }
        rosters.letTheStartPass(gameId);

        assertAnswer(Person.REDS_CAPTAIN, REPORT, report(), true);
        assertAnswer(Person.BLUES_CAPTAIN, CONFIRM, confirm(), true);
    }

    @Test
    void whenAnActIsPossible_theButtonSaysSo() {
        Person admin = Person.LEAGUE_ADMIN;
        assertPossible(admin, REPORT, FORFEIT);

        reportedBy(Person.REDS_CAPTAIN);
        assertPossible(admin, REPORT, CONFIRM, DISPUTE, FORFEIT);

        change(of(admin), confirm());
        assertPossible(admin, REOPEN);

        startOver();
        change(of(admin), forfeit());
        assertPossible(admin);

        startOver();
        change(of(admin), "archiveLeague(leagueId: %s)".formatted(leagueId));
        assertPossible(admin);
    }

    @Test
    void inAGroupsGame_nobodyHasTheseActs() {
        GroupTestFixtures groups =
                new GroupTestFixtures(of(Person.ORGANIZATION_ADMIN).tester());
        String groupId = groups.createGroup("Settle Group");
        Account played = of(Person.LEAGUE_MEMBER);
        groups.addMember(groupId, played.tester(), played.id());
        String groupGame =
                groups.firstGameOwnedBy(of(Person.ORGANIZATION_ADMIN).id(), groups.createGameSeries(groupId));
        change(of(Person.ORGANIZATION_ADMIN), RosterMutations.addSide(groupGame, "Home", played.id()));
        change(of(Person.ORGANIZATION_ADMIN), RosterMutations.addSide(groupGame, "Away"));
        List<Long> sides = rosters.sidesOf(Long.valueOf(groupGame));
        String report = LeagueTestFixtures.report(groupGame, sides.getFirst(), 3, sides.getLast(), 1);

        for (Account person : List.of(played, of(Person.ORGANIZATION_ADMIN))) {
            for (String action : List.of(REPORT, CONFIRM, DISPUTE, REOPEN, FORFEIT)) {
                assertThat(can(person, groupGame, action)).as(action).isFalse();
            }
            assertRefused(person, report);
        }
    }

    @Test
    void askingWhetherTheViewerMay_costsAListOneStatementMore_howeverManyGames() {
        String asked = "a: can(action: START) b: can(action: ENTER_STATS)";
        String withTheResult = asked
                + " c: can(action: REPORT_RESULT) d: can(action: CONFIRM_RESULT) e: can(action: DISPUTE_RESULT)"
                + " f: can(action: REOPEN_RESULT) g: can(action: FORFEIT)";
        assertCostsOneStatementMore(1, asked, withTheResult);

        for (int more = 0; more < 4; more++) {
            leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        }
        assertCostsOneStatementMore(5, asked, withTheResult);
    }

    private void assertCostsOneStatementMore(int games, String asked, String withTheResult) {
        Statements before = listOfGames(games, asked);
        Statements after = listOfGames(games, withTheResult);
        assertThat(after.count()).as("%s\n%s", before, after).isEqualTo(before.count() + 1);
    }

    private Statements listOfGames(int games, String asked) {
        return StatementCounter.preparedStatements(() -> of(Person.BLUES_CAPTAIN)
                .tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { games(first: 10) { edges { node { %s } } } } } }
                        """.formatted(leagueId, seasonId, asked))
                .execute()
                .path("league.season.games.edges[*].node.a")
                .entityList(Boolean.class)
                .hasSize(games));
    }

    private void assertOnly(Set<Person> allowed, String action, String mutation, Runnable before) {
        SoftAssertions.assertSoftly(softly -> {
            for (Person person : Person.values()) {
                startOver();
                before.run();
                softly.assertThat(can(of(person), gameId, action))
                        .as("%s: the button of %s", person, action)
                        .isEqualTo(allowed.contains(person));
                softly.assertThat(mutationTypename(of(person), mutation).endsWith("Response"))
                        .as("%s: the act of %s", person, action)
                        .isEqualTo(allowed.contains(person));
            }
        });
    }

    private void assertAnswer(Person person, String action, String mutation, boolean expected) {
        assertThat(can(of(person), gameId, action)).as("the button").isEqualTo(expected);
        assertThat(mutationTypename(of(person), mutation).endsWith("Response"))
                .as("the act")
                .isEqualTo(expected);
    }

    private void assertPossible(Person person, String... expected) {
        assertThat(List.of(REPORT, CONFIRM, DISPUTE, REOPEN, FORFEIT).stream()
                        .filter(action -> can(of(person), gameId, action)))
                .containsExactly(expected);
    }

    private static boolean can(Account person, String gameId, String action) {
        return (boolean) field(body(person, "{ game(id: %s) { can(action: %s) } }".formatted(gameId, action)), "game")
                .get("can");
    }

    private void startOver() {
        jdbcTemplate.update("DELETE FROM game_result WHERE id = ?", Long.valueOf(gameId));
        jdbcTemplate.update("UPDATE game SET game_status = 'SCHEDULED' WHERE id = ?", Long.valueOf(gameId));
    }

    private void reportedBy(Person person) {
        change(of(person), report());
    }

    private String report() {
        return LeagueTestFixtures.report(gameId, redsSideId, 3, bluesSideId, 1);
    }

    private String confirm() {
        return "confirmGameResult(input: { gameId: %s })".formatted(gameId);
    }

    private String forfeit() {
        return "forfeitGame(input: { gameId: %s, winnerSideId: %s })".formatted(gameId, redsSideId);
    }

    private void makeAdmin(Person person) {
        leagues.changeRole(leagueId, of(person).id(), "ADMIN");
    }

    private void playsFor(Person person, String teamId) {
        leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, of(person).id()));
    }

    private void captains(Person person, String teamId) {
        leagues.rosterAndCaptain(
                teamId, leagues.memberId(leagueId, of(person).id()), of(person).id());
    }

    private Account of(Person person) {
        return people.get(person);
    }

    private static Set<Person> with(Set<Person> some, Person... more) {
        Set<Person> all = EnumSet.copyOf(some);
        all.addAll(List.of(more));
        return all;
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
