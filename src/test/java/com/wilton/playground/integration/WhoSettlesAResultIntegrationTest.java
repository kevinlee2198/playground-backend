package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WhoSettlesAResultIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REPORT = "REPORT_RESULT";
    private static final String SETTLE = "SETTLE_RESULT";
    private static final String CONFIRM = "CONFIRM_RESULT";
    private static final String DISPUTE = "DISPUTE_RESULT";
    private static final String WITHDRAW = "WITHDRAW_RESULT";
    private static final String REOPEN = "REOPEN_RESULT";
    private static final String FORFEIT = "FORFEIT";
    private static final List<String> ACTS = List.of(REPORT, SETTLE, CONFIRM, DISPUTE, WITHDRAW, REOPEN, FORFEIT);

    private enum Person {
        ORGANIZATION_ADMIN,
        LEAGUE_ADMIN,
        ADMIN_WHO_PLAYS_FOR_THE_REDS,
        SCOREKEEPER,
        SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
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
        for (Person scorekeeper : List.of(Person.SCOREKEEPER, Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS)) {
            leagues.changeRole(leagueId, of(scorekeeper).id(), "SCOREKEEPER");
        }
        playsFor(Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS, redsId);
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
    void bothTeams_theAdmins_andTheScorekeepersReport() {
        assertOnly(
                with(
                        ADMINS,
                        Person.SCOREKEEPER,
                        Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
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
    void whatAnAdminOrAScorekeeperOfNeitherTeamReports_isSettled() {
        for (Person person : List.of(
                Person.ORGANIZATION_ADMIN,
                Person.LEAGUE_ADMIN,
                Person.ADMIN_WHO_PLAYS_FOR_THE_REDS,
                Person.SCOREKEEPER,
                Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
                Person.REDS_CAPTAIN)) {
            startOver();
            boolean settles = ADMINS.contains(person) || person == Person.SCOREKEEPER;
            assertThat(can(of(person), gameId, SETTLE)).as("%s", person).isEqualTo(settles);

            reportedBy(person);

            assertThat(statusOf(gameId)).as("%s", person).isEqualTo("COMPLETE");
            assertThat(isConfirmed(gameId)).as("%s", person).isEqualTo(settles);
        }
    }

    @Test
    void theOtherCaptain_theScorekeeper_andEveryAdminConfirm() {
        assertOnly(
                with(ADMINS, Person.SCOREKEEPER, Person.BLUES_CAPTAIN),
                CONFIRM,
                confirm(),
                () -> reportedBy(Person.REDS_CAPTAIN));
    }

    @Test
    void theOtherTeamObjects_andNobodyElse() {
        assertOnly(
                EnumSet.of(Person.BLUES_CAPTAIN, Person.BLUES_PLAYER),
                DISPUTE,
                LeagueTestFixtures.dispute(gameId),
                () -> reportedBy(Person.REDS_CAPTAIN));
    }

    @Test
    void whoReported_andTheirCaptain_takeItBack() {
        assertOnly(
                EnumSet.of(Person.REDS_CAPTAIN, Person.REDS_PLAYER),
                WITHDRAW,
                LeagueTestFixtures.withdraw(gameId),
                () -> reportedBy(Person.REDS_PLAYER));
    }

    @Test
    void everyAdminReopensWhatWaits_andNobodyElse() {
        assertOnly(ADMINS, REOPEN, LeagueTestFixtures.reopen(gameId), () -> reportedBy(Person.REDS_CAPTAIN));
    }

    @Test
    void everyAdminReopens_andNobodyElse() {
        assertOnly(ADMINS, REOPEN, LeagueTestFixtures.reopen(gameId), () -> {
            reportedBy(Person.REDS_CAPTAIN);
            change(of(Person.LEAGUE_ADMIN), confirm());
        });
    }

    @Test
    void everyAdminForfeits_andNobodyElse() {
        assertOnly(ADMINS, FORFEIT, forfeit(), () -> {});
    }

    @Test
    void whoCaptainsBothTeams_reportsAndTakesBack_butNeverConfirmsNorObjects() {
        captains(Person.REDS_CAPTAIN, bluesId);

        assertAnswer(Person.REDS_CAPTAIN, REPORT, report(), true);
        assertAnswer(Person.REDS_CAPTAIN, CONFIRM, confirm(), false);
        assertAnswer(Person.REDS_CAPTAIN, DISPUTE, LeagueTestFixtures.dispute(gameId), false);
        assertAnswer(Person.REDS_CAPTAIN, WITHDRAW, LeagueTestFixtures.withdraw(gameId), true);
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
    void bothTeams_theAdmins_andTheScorekeepersSeeTheScoreThatWaits() {
        reportedBy(Person.REDS_PLAYER);

        assertRead(
                with(
                        ADMINS,
                        Person.SCOREKEEPER,
                        Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
                        Person.REDS_CAPTAIN,
                        Person.REDS_PLAYER,
                        Person.BLUES_CAPTAIN,
                        Person.BLUES_PLAYER,
                        Person.PLAYER_OF_BOTH),
                person -> map(game(person, "result { waiting { isDisputed } }").get("result"))
                                .get("waiting")
                        != null);
    }

    @Test
    void thePeopleOfTheGameAndTheLeagueReadTheHistory_itsNotesOnlyTheCaptains_theAdmins_andWhoWroteThem() {
        reportedBy(Person.REDS_CAPTAIN);
        change(
                of(Person.BLUES_PLAYER),
                "disputeGameResult(input: { gameId: %s, note: \"It was 1:3\" })".formatted(gameId));

        assertRead(
                EnumSet.complementOf(EnumSet.of(Person.STRANGER)),
                person -> game(person, "changes(first: 1) { edges { node { id } } }")
                                .get("changes")
                        != null);
        assertRead(with(ADMINS, Person.REDS_CAPTAIN, Person.BLUES_CAPTAIN, Person.BLUES_PLAYER), person -> {
            Map<String, Object> changes = map(game(person, "changes(first: 1) { edges { node { note } } }")
                    .get("changes"));
            return changes != null
                    && map(listOf(changes.get("edges")).getFirst().get("node")).get("note") != null;
        });
    }

    @Test
    void whenAnActIsPossible_theButtonSaysSo() {
        Person admin = Person.LEAGUE_ADMIN;
        assertPossible(admin, REPORT, SETTLE, FORFEIT);
        assertPossible(Person.REDS_CAPTAIN, REPORT);

        reportedBy(Person.REDS_CAPTAIN);
        assertPossible(admin, REPORT, SETTLE, CONFIRM, REOPEN, FORFEIT);
        assertPossible(Person.REDS_CAPTAIN, REPORT, WITHDRAW);
        assertPossible(Person.BLUES_CAPTAIN, REPORT, CONFIRM, DISPUTE);

        change(of(admin), confirm());
        assertPossible(admin, REPORT, SETTLE, REOPEN);
        assertPossible(Person.BLUES_CAPTAIN);

        startOver();
        change(of(admin), forfeit());
        assertPossible(admin, REOPEN);

        startOver();
        change(of(admin), "archiveLeague(leagueId: %s)".formatted(leagueId));
        assertPossible(admin);
    }

    @Test
    void whatIsAlreadySo_isASuccessOnlyForWhoMayDoIt_andNobodyHasTheButton() {
        SoftAssertions.assertSoftly(softly -> {
            reportedBy(Person.REDS_CAPTAIN);
            change(of(Person.BLUES_CAPTAIN), confirm());
            assertOnlySucceedsAgain(softly, with(ADMINS, Person.SCOREKEEPER, Person.BLUES_CAPTAIN), CONFIRM, confirm());

            change(of(Person.LEAGUE_ADMIN), LeagueTestFixtures.reopen(gameId));
            assertOnlySucceedsAgain(softly, ADMINS, REOPEN, LeagueTestFixtures.reopen(gameId));

            reportedBy(Person.REDS_PLAYER);
            change(of(Person.REDS_PLAYER), LeagueTestFixtures.withdraw(gameId));
            assertOnlySucceedsAgain(
                    softly,
                    with(
                            ADMINS,
                            Person.SCOREKEEPER,
                            Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
                            Person.REDS_CAPTAIN,
                            Person.REDS_PLAYER,
                            Person.BLUES_CAPTAIN,
                            Person.BLUES_PLAYER,
                            Person.PLAYER_OF_BOTH),
                    WITHDRAW,
                    LeagueTestFixtures.withdraw(gameId));

            change(of(Person.LEAGUE_ADMIN), forfeit());
            assertOnlySucceedsAgain(softly, ADMINS, FORFEIT, forfeit());
        });
    }

    @Test
    void theScoreThatCounts_isASuccessAgainForWhoeverCouldHaveSentIt_andOnlyAdminsHaveTheButton() {
        reportedBy(Person.REDS_CAPTAIN);
        change(of(Person.BLUES_CAPTAIN), confirm());
        Set<Person> senders = with(
                ADMINS,
                Person.SCOREKEEPER,
                Person.SCOREKEEPER_WHO_PLAYS_FOR_THE_REDS,
                Person.REDS_CAPTAIN,
                Person.REDS_PLAYER,
                Person.BLUES_CAPTAIN,
                Person.BLUES_PLAYER,
                Person.PLAYER_OF_BOTH);

        SoftAssertions.assertSoftly(softly -> {
            for (Person person : Person.values()) {
                softly.assertThat(can(of(person), gameId, REPORT))
                        .as("the button of %s", person)
                        .isEqualTo(ADMINS.contains(person));
                softly.assertThat(mutationTypename(of(person), report()).endsWith("Response"))
                        .as("%s again", person)
                        .isEqualTo(senders.contains(person));
            }
        });
    }

    private void assertOnlySucceedsAgain(SoftAssertions softly, Set<Person> allowed, String action, String mutation) {
        for (Person person : Person.values()) {
            softly.assertThat(can(of(person), gameId, action))
                    .as("%s: the button of %s", person, action)
                    .isFalse();
            softly.assertThat(mutationTypename(of(person), mutation).endsWith("Response"))
                    .as("%s: %s again", person, action)
                    .isEqualTo(allowed.contains(person));
        }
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
            for (String action : ACTS) {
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
                + " f: can(action: REOPEN_RESULT) g: can(action: FORFEIT) h: can(action: SETTLE_RESULT)"
                + " i: can(action: WITHDRAW_RESULT)";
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

    private void assertRead(Set<Person> allowed, Predicate<Account> reads) {
        SoftAssertions.assertSoftly(softly -> {
            for (Person person : Person.values()) {
                softly.assertThat(reads.test(of(person))).as("%s", person).isEqualTo(allowed.contains(person));
            }
            softly.assertThat(reads.test(new Account(graphQlTester, null)))
                    .as("a visitor")
                    .isFalse();
        });
    }

    private Map<String, Object> game(Account person, String asked) {
        return field(body(person, "{ game(id: %s) { %s } }".formatted(gameId, asked)), "game");
    }

    private void assertAnswer(Person person, String action, String mutation, boolean expected) {
        assertThat(can(of(person), gameId, action)).as("the button").isEqualTo(expected);
        assertThat(mutationTypename(of(person), mutation).endsWith("Response"))
                .as("the act")
                .isEqualTo(expected);
    }

    private void assertPossible(Person person, String... expected) {
        assertThat(ACTS.stream().filter(action -> can(of(person), gameId, action)))
                .containsExactly(expected);
    }

    private static boolean can(Account person, String gameId, String action) {
        return (boolean) field(body(person, "{ game(id: %s) { can(action: %s) } }".formatted(gameId, action)), "game")
                .get("can");
    }

    private String statusOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT game_status FROM game WHERE id = ?", String.class, Long.valueOf(gameId));
    }

    private boolean isConfirmed(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT confirmed_at IS NOT NULL FROM game_result WHERE id = ?", Boolean.class, Long.valueOf(gameId));
    }

    private void startOver() {
        jdbcTemplate.update("DELETE FROM game_change WHERE game_id = ?", Long.valueOf(gameId));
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
        return LeagueTestFixtures.confirm(gameId, redsSideId, 3, bluesSideId, 1);
    }

    private String forfeit() {
        return LeagueTestFixtures.forfeit(gameId, redsSideId);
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
