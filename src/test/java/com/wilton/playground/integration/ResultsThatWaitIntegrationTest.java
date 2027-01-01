package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addToTeam;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class ResultsThatWaitIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Nested
    class InALeague {

        private final Map<String, Account> people = new LinkedHashMap<>();
        private LeagueTestFixtures leagues;
        private String leagueId;
        private String seasonId;
        private String redsId;
        private String bluesId;
        private String gameId;

        @BeforeEach
        void aGameOfTheRedsAndTheBluesThatHasBegun() {
            Account admin = account("waits-admin");
            people.put("admin", admin);
            leagues = new LeagueTestFixtures(admin.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("Waits Org"), "Waits League", "PUBLIC");
            seasonId = leagues.createSeason(leagueId);
            redsId = leagues.createTeam(seasonId, "Reds");
            bluesId = leagues.createTeam(seasonId, "Blues");
            for (String name : List.of(
                    "adminOfTheReds", "scorekeeper", "redsCaptain", "redsPlayer", "bluesCaptain", "bluesPlayer")) {
                Account person = account("waits-" + name);
                leagues.addMember(leagueId, person.tester(), person.id());
                people.put(name, person);
            }
            people.put("stranger", account("waits-stranger"));
            leagues.changeRole(leagueId, person("adminOfTheReds").id(), "ADMIN");
            leagues.changeRole(leagueId, person("scorekeeper").id(), "SCOREKEEPER");
            captains("redsCaptain", redsId);
            captains("bluesCaptain", bluesId);
            playsFor("adminOfTheReds", redsId);
            playsFor("redsPlayer", redsId);
            playsFor("bluesPlayer", bluesId);
            gameId = aGameThatHasBegun();
        }

        enum Situation {
            NOTHING_SENT("adminOfTheReds, redsCaptain, redsPlayer, bluesCaptain, bluesPlayer", _ -> {}),
            SENT_BY_A_PLAYER("bluesCaptain", league -> league.change("redsPlayer", league.report(3, 1))),
            SENT_BY_A_CAPTAIN("bluesCaptain", league -> league.change("redsCaptain", league.report(3, 1))),
            SENT_AND_TAKEN_BACK(NOTHING_SENT.waitsFor, league -> {
                league.change("redsPlayer", league.report(3, 1));
                league.change("redsPlayer", LeagueTestFixtures.withdraw(league.gameId));
            }),
            ANOTHER_SCORE_SENT("admin, adminOfTheReds, redsCaptain", league -> {
                league.change("redsPlayer", league.report(3, 1));
                league.change("bluesPlayer", league.report(1, 3));
            }),
            DISPUTED("admin, " + NOTHING_SENT.waitsFor, league -> {
                league.change("redsPlayer", league.report(3, 1));
                league.change("bluesCaptain", LeagueTestFixtures.dispute(league.gameId));
            }),
            CONFIRMED("", league -> {
                league.change("redsPlayer", league.report(3, 1));
                league.change("bluesCaptain", league.confirm(3, 1));
            }),
            WON_BY_FORFEIT(
                    "",
                    league -> league.change(
                            "admin",
                            LeagueTestFixtures.forfeit(league.gameId, league.leagues.sideId(league.gameId, "Reds")))),
            CANCELLED("", league -> league.hasStatus("CANCELLED"));

            private final String waitsFor;
            private final Consumer<InALeague> arrange;

            Situation(String waitsFor, Consumer<InALeague> arrange) {
                this.waitsFor = waitsFor;
                this.arrange = arrange;
            }
        }

        @ParameterizedTest
        @EnumSource(Situation.class)
        void theGameWaitsFor(Situation situation) {
            situation.arrange.accept(this);

            assertWaitsFor(situation.waitsFor);
        }

        @Test
        void withoutACaptainOfTheOtherTeam_itWaitsForTheAdmins() {
            jdbcTemplate.update(
                    "UPDATE league_team_player SET captain = false WHERE team_id = ?", Long.valueOf(bluesId));

            change("redsPlayer", report(3, 1));

            assertWaitsFor("admin, adminOfTheReds");
        }

        @Test
        void aCaptainWithoutAnAccount_isNoneWhoCouldConfirm() {
            jdbcTemplate.update(
                    "UPDATE league_team_player SET captain = false WHERE team_id = ?", Long.valueOf(bluesId));
            String playerId = leagues.addPlayerToTeam(bluesId, leagues.addTypedName(leagueId, "Typed Name"));
            jdbcTemplate.update("UPDATE league_team_player SET captain = true WHERE id = ?", Long.valueOf(playerId));

            change("redsPlayer", report(3, 1));

            assertWaitsFor("admin, adminOfTheReds");
        }

        @Test
        void aCaptainWhoIsOnTheSendingTeamToo_cannotConfirm_soItWaitsForTheAdmins() {
            playsFor("bluesCaptain", redsId);

            change("redsPlayer", report(3, 1));

            assertWaitsFor("admin, adminOfTheReds");
        }

        @Test
        void aCaptainWhoDoesNotPlay_isStillAsked() {
            rosters.sayOut(person("bluesCaptain").id(), Long.valueOf(gameId));
            assertThat(peopleItWaitsFor()).contains("bluesCaptain");

            change("redsPlayer", report(3, 1));

            assertWaitsFor("bluesCaptain");
        }

        @Test
        void aStandInWhoIsNotOnTheRoster_isNotAsked() {
            change(
                    "admin",
                    addToTeam(
                            gameId,
                            leagues.sideId(gameId, "Reds"),
                            person("stranger").id()));

            assertWaitsFor(Situation.NOTHING_SENT.waitsFor);
        }

        @Test
        void whoeverLeftTheLeague_isNotAsked() {
            leagues.removeMember(leagueId, person("redsPlayer").id());

            assertWaitsFor("adminOfTheReds, redsCaptain, bluesCaptain, bluesPlayer");
        }

        @Test
        void theStepSaysWhatToDo_fromSendingTheScoreToDecidingIt() {
            assertThat(steps())
                    .isEqualTo(Map.of(
                            "adminOfTheReds", "ENTER",
                            "redsCaptain", "SEND",
                            "redsPlayer", "SEND",
                            "bluesCaptain", "SEND",
                            "bluesPlayer", "SEND"));

            change("redsPlayer", report(3, 1));
            assertThat(steps()).isEqualTo(Map.of("bluesCaptain", "CONFIRM"));

            change("bluesPlayer", report(1, 3));
            assertThat(steps())
                    .isEqualTo(Map.of("admin", "DECIDE", "adminOfTheReds", "DECIDE", "redsCaptain", "CONFIRM"));
        }

        @Test
        void afterTwoWeeks_theGameStillSaysTheStep_andAVisitorHasNone() {
            rosters.startIn(gameId, Duration.ofDays(-30));

            assertThat(peopleItWaitsFor()).isEmpty();
            assertThat(stepOf(person("redsPlayer"), gameId)).isEqualTo("SEND");
            assertThat(stepOf(new Account(graphQlTester, null), gameId)).isNull();
        }

        @Test
        void theStepsOfTwentyGames_costAsManyReadsAsOfOne() {
            long ofOne = readsOfTheSteps(1);
            for (int more = 0; more < 19; more++) {
                aGameThatHasBegun();
            }

            assertThat(readsOfTheSteps(20)).isEqualTo(ofOne);
        }

        private long readsOfTheSteps(int expected) {
            return StatementCounter.preparedStatements(() -> assertThat(person("redsPlayer")
                                    .tester()
                                    .document("{ games(input: { expectsMe: true }, first: 20) {"
                                            + " edges { node { viewerScoreStep } } } }")
                                    .execute()
                                    .path("games.edges[*].node.viewerScoreStep")
                                    .entityList(String.class)
                                    .get())
                            .hasSize(expected)
                            .containsOnly("SEND"))
                    .count();
        }

        @Test
        void thePlayersOfADeletedTeam_areNotAsked_andTheAdminsAnswerInItsPlace() {
            change("admin", "deleteLeagueTeam(teamId: %s)".formatted(bluesId));
            assertWaitsFor("adminOfTheReds, redsCaptain, redsPlayer");

            change("redsPlayer", report(3, 1));
            assertWaitsFor("admin, adminOfTheReds");
        }

        @Test
        void whoeverSentTheScoreAndLeadsTheOtherTeamSince_cannotConfirm_soItWaitsForTheAdmins() {
            change("redsPlayer", report(3, 1));
            leagues.removePlayerFromTeam(
                    redsId, leagues.memberId(leagueId, person("redsPlayer").id()));
            captains("redsPlayer", bluesId);

            assertWaitsFor("admin, adminOfTheReds");
        }

        @Test
        void inASeasonThatIsOver_itWaitsForTheSamePeople() {
            change("admin", "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
            assertWaitsFor(Situation.NOTHING_SENT.waitsFor);

            change("redsPlayer", report(3, 1));
            assertWaitsFor("bluesCaptain");
        }

        @Test
        void aGameStartedLongAfterItsTime_staysForTwoWeeksFromItsRealStart() {
            change("admin", "startGame(input: { id: %s })".formatted(gameId));
            rosters.startIn(gameId, Duration.ofDays(-30));
            assertWaitsFor(Situation.NOTHING_SENT.waitsFor);

            jdbcTemplate.update(
                    "UPDATE game SET started_at = now() - INTERVAL '15 days' WHERE id = ?", Long.valueOf(gameId));
            assertThat(peopleItWaitsFor()).isEmpty();
        }

        @Test
        void whoeverPlaysForSeveralTeams_andRunsSomethingElsewhere_hasAllOfIt_eachGameOnce() {
            Account player = person("redsPlayer");
            playsFor("redsPlayer", bluesId);
            String otherSeasonId = leagues.createSeason(leagueId, "Another Season");
            String greensId = leagues.createTeam(otherSeasonId, "Greens");
            playsFor("redsPlayer", greensId);
            String inTheOtherSeason = leagues.scheduleGameThatHasBegun(
                    otherSeasonId, greensId, leagues.createTeam(otherSeasonId, "Greys"), "PUBLIC");
            String ofTheirOwn = createdGame(player, createGame(BASKETBALL, "PUBLIC", Duration.ofDays(1), null));
            rosters.letTheStartPass(ofTheirOwn);

            assertThat(waitingFor(player)).containsExactlyInAnyOrder(gameId, inTheOtherSeason, ofTheirOwn);
        }

        @Test
        void aBlockWithTheOwner_hidesItFromNobodyInTheLineUp() {
            block(person("bluesCaptain"), person("admin"));

            assertWaitsFor(Situation.NOTHING_SENT.waitsFor);
        }

        @Test
        void aBlockWithTheOwner_hidesItNeitherFromACaptainNamedLater_norFromAnotherAdmin() {
            for (String name : List.of("laterCaptain", "otherAdmin")) {
                Account person = account("waits-" + name);
                leagues.addMember(leagueId, person.tester(), person.id());
                people.put(name, person);
            }
            captains("laterCaptain", bluesId);
            leagues.changeRole(leagueId, person("otherAdmin").id(), "ADMIN");
            change("redsPlayer", report(3, 1));
            change("bluesPlayer", LeagueTestFixtures.dispute(gameId));
            change("redsPlayer", report(4, 1));
            block(person("laterCaptain"), person("admin"));
            block(person("otherAdmin"), person("admin"));

            for (String name : List.of("laterCaptain", "otherAdmin")) {
                assertThat(can(name, "CONFIRM_RESULT")).as(name).isTrue();
            }
            assertThat(peopleItWaitsFor()).contains("laterCaptain", "otherAdmin");
        }

        @ParameterizedTest
        @CsvSource({"13, true", "15, false"})
        void aGameLeavesTwoWeeksAfterItsStart(int daysSinceTheStart, boolean isListed) {
            rosters.startIn(gameId, Duration.ofDays(-daysSinceTheStart));

            assertThat(peopleItWaitsFor().isEmpty()).isEqualTo(!isListed);
        }

        @Test
        void aGameStillAhead_orOfAnArchivedLeague_waitsForNobody() {
            rosters.startIn(gameId, Duration.ofHours(1));
            assertWaitsFor("");

            rosters.startIn(gameId, Duration.ofHours(-1));
            jdbcTemplate.update("UPDATE community SET archived_at = now() WHERE id = ?", Long.valueOf(leagueId));
            assertWaitsFor("");
        }

        @Test
        void theNewestIsFirst_acrossPages_andAVisitorHasNone() {
            String older = aGameThatHasBegun();
            String oldest = aGameThatHasBegun();
            rosters.startIn(older, Duration.ofDays(-1));
            rosters.startIn(oldest, Duration.ofDays(-2));
            GraphQlTester player = person("redsPlayer").tester();

            Map<String, Object> first = page(player, "first: 2");
            Object cursor = map(first.get("pageInfo")).get("endCursor");

            assertThat(idsIn(first)).containsExactly(gameId, older);
            assertThat(idsIn(page(player, "first: 2, after: \"%s\"".formatted(cursor))))
                    .containsExactly(oldest);
            assertThat(idsIn(page(graphQlTester, "first: 2"))).isEmpty();
        }

        @Test
        void twenty_costAsManyReadsAsOne() {
            long forOne = readsOfTheList("redsPlayer", 1);
            for (int more = 0; more < 19; more++) {
                aGameThatHasBegun();
            }

            assertThat(readsOfTheList("redsPlayer", 20)).isEqualTo(forOne);
        }

        @Test
        void aSeasonsGamesThatNeedAResult_areThoseBegunWithoutAConfirmedOne_oldestFirst() {
            String sent = aGameThatHasBegun();
            rosters.startIn(sent, Duration.ofDays(-30));
            change("redsPlayer", reportOf(sent, 3, 1));
            String running = aGameThatHasBegun();
            rosters.startIn(running, Duration.ofHours(1));
            jdbcTemplate.update(
                    "UPDATE game SET game_status = 'IN_PROGRESS', started_at = now() WHERE id = ?",
                    Long.valueOf(running));
            String coming = leagues.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
            List<String> over = new ArrayList<>();
            for (Situation situation : List.of(Situation.CONFIRMED, Situation.WON_BY_FORFEIT, Situation.CANCELLED)) {
                String needsOne = gameId;
                gameId = aGameThatHasBegun();
                situation.arrange.accept(this);
                over.add(gameId);
                gameId = needsOne;
            }

            assertThat(gamesOfTheSeason("needsResult: true")).containsExactly(sent, gameId, running);
            assertThat(gamesOfTheSeason("needsResult: false"))
                    .contains(coming)
                    .containsAll(over)
                    .hasSize(7);
        }

        @Test
        void aDivisionsGamesThatNeedAResult_areOfThatDivision() {
            String divisionId = leagues.createDivision(seasonId, "North");
            LeagueTestFixtures.putInDivision(jdbcTemplate, redsId, divisionId);
            leagues.scheduleGameThatHasBegun(seasonId, bluesId, leagues.createTeam(seasonId, "Greens"), "PUBLIC");

            assertThat(gamesOfTheSeason("needsResult: true")).hasSize(2);
            assertThat(gamesOfTheSeason("needsResult: true, divisionId: " + divisionId))
                    .containsExactly(gameId);
        }

        @Nested
        class WhenNobodyOfEitherTeamHasAnAccount {

            private String greensId;
            private String greysId;

            @BeforeEach
            void aGameOfTwoTeamsOfTypedNames() {
                greensId = aTeamOfTypedNames("Greens");
                greysId = aTeamOfTypedNames("Greys");
                gameId = aGameOfTheirs();
            }

            @ParameterizedTest
            @ValueSource(strings = {"REGULAR", "FRIENDLY"})
            void itWaitsForEveryAdmin(String kind) {
                change("admin", "updateGame(input: { id: %s, kind: %s })".formatted(gameId, kind));

                assertWaitsFor("admin, adminOfTheReds");
            }

            @Test
            void aStandInWithAnAccount_cannotSendIt_soItStillWaitsForTheAdmins() {
                change(
                        "admin",
                        addToTeam(
                                gameId,
                                leagues.sideId(gameId, "Greens"),
                                person("stranger").id()));

                assertWaitsFor("admin, adminOfTheReds");
            }

            @Test
            void whoeverOnlyOwnsTheGameByName_isNotAskedWithTheAdmins() {
                GameRolesByHand.makeOwner(
                        jdbcTemplate, gameId, person("stranger").id());

                assertWaitsFor("admin, adminOfTheReds");
            }

            @Test
            void onePlayerWithAnAccount_isAskedInsteadOfTheAdmins() {
                playsFor("redsPlayer", greysId);

                assertWaitsFor("redsPlayer");
            }

            @Test
            void twoWeeksLater_orInAnArchivedLeague_itWaitsForNobody() {
                rosters.startIn(gameId, Duration.ofDays(-15));
                assertThat(peopleItWaitsFor()).isEmpty();

                rosters.startIn(gameId, Duration.ofDays(-13));
                assertThat(peopleItWaitsFor()).containsExactly("admin", "adminOfTheReds");

                jdbcTemplate.update("UPDATE community SET archived_at = now() WHERE id = ?", Long.valueOf(leagueId));
                assertWaitsFor("");
            }

            @Test
            void twenty_costAnAdminAsManyReadsAsOne() {
                long forOne = readsOfTheList("admin", 1);
                for (int more = 0; more < 19; more++) {
                    aGameOfTheirs();
                }

                assertThat(readsOfTheList("admin", 20)).isEqualTo(forOne);
            }

            private String aTeamOfTypedNames(String name) {
                String teamId = leagues.createTeam(seasonId, name);
                leagues.addPlayerToTeam(teamId, leagues.addTypedName(leagueId, "Typed for " + name));
                return teamId;
            }

            private String aGameOfTheirs() {
                return leagues.scheduleGameThatHasBegun(seasonId, greensId, greysId, "PUBLIC");
            }
        }

        private void assertWaitsFor(String names) {
            List<String> expected = names.isEmpty() ? List.of() : List.of(names.split(", "));
            assertThat(peopleItWaitsFor()).containsExactlyInAnyOrderElementsOf(expected);
            assertThat(peopleWhoseTurnItIsByWhatCanSays()).containsExactlyInAnyOrderElementsOf(expected);
            assertThat(steps()).isEqualTo(stepsByWhatCanSays(expected));
        }

        private Map<String, String> steps() {
            Map<String, String> steps = new TreeMap<>();
            people.forEach((name, person) -> {
                String step = stepOf(person, gameId);
                if (step != null) {
                    steps.put(name, step);
                }
            });
            return steps;
        }

        private Map<String, String> stepsByWhatCanSays(List<String> names) {
            Map<String, Object> result = resultRow();
            Map<String, String> steps = new TreeMap<>();
            for (String name : names) {
                if (result.get("objected_at") != null && name.startsWith("admin")) {
                    steps.put(name, "DECIDE");
                } else if (result.get("reported_at") != null) {
                    steps.put(name, "CONFIRM");
                } else {
                    steps.put(name, can(name, "SETTLE_RESULT") ? "ENTER" : "SEND");
                }
            }
            return steps;
        }

        private Map<String, Object> resultRow() {
            return jdbcTemplate
                    .queryForList("SELECT reported_at, objected_at FROM game_result WHERE id = ?", Long.valueOf(gameId))
                    .stream()
                    .findFirst()
                    .orElse(Map.of());
        }

        private List<String> peopleItWaitsFor() {
            return people.keySet().stream()
                    .filter(name -> waitingFor(person(name)).contains(gameId))
                    .toList();
        }

        private List<String> peopleWhoseTurnItIsByWhatCanSays() {
            Map<String, Object> result = resultRow();
            boolean isSent = result.get("reported_at") != null;
            boolean isDisputed = result.get("objected_at") != null;
            List<String> admins = List.of("admin", "adminOfTheReds");
            boolean aCaptainMayConfirm =
                    List.of("redsCaptain", "bluesCaptain").stream().anyMatch(name -> can(name, "CONFIRM_RESULT"));
            boolean aPlayerMaySend =
                    people.keySet().stream().anyMatch(name -> isOnATeam(name) && can(name, "REPORT_RESULT"));
            return people.keySet().stream()
                    .filter(name -> {
                        if (admins.contains(name) && (isDisputed || isSent)) {
                            return can(name, isSent ? "CONFIRM_RESULT" : "REPORT_RESULT")
                                    && (isDisputed || !aCaptainMayConfirm);
                        }
                        if (isSent) {
                            return !name.equals("scorekeeper") && can(name, "CONFIRM_RESULT");
                        }
                        return can(name, "REPORT_RESULT")
                                && (isOnATeam(name) || admins.contains(name) && !aPlayerMaySend);
                    })
                    .toList();
        }

        private boolean isOnATeam(String name) {
            return jdbcTemplate.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM league_team_player tp JOIN person p ON p.id = tp.person_id"
                            + " JOIN game_side s ON s.league_team_id = tp.team_id"
                            + " WHERE s.game_id = ? AND p.user_id = ? AND tp.ended_at IS NULL)",
                    Boolean.class,
                    Long.valueOf(gameId),
                    person(name).id());
        }

        private boolean can(String name, String action) {
            return ResultsThatWaitIntegrationTest.can(person(name), gameId, action);
        }

        private long readsOfTheList(String name, int expected) {
            return StatementCounter.preparedStatements(
                            () -> assertThat(waitingFor(person(name))).hasSize(expected))
                    .count();
        }

        private List<String> gamesOfTheSeason(String filter) {
            return person("admin")
                    .tester()
                    .document(
                            "{ league(idOrSlug: \"%s\") { season(id: %s) { games(first: 20, sort: SCHEDULED_AT_ASC, filter: { %s }) { edges { node { id } } } } } }"
                                    .formatted(leagueId, seasonId, filter))
                    .execute()
                    .path("league.season.games.edges[*].node.id")
                    .entityList(String.class)
                    .get();
        }

        private Account person(String name) {
            return people.get(name);
        }

        private String aGameThatHasBegun() {
            return leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        }

        private String report(int reds, int blues) {
            return reportOf(gameId, reds, blues);
        }

        private String reportOf(String game, int reds, int blues) {
            return LeagueTestFixtures.report(
                    game, leagues.sideId(game, "Reds"), reds, leagues.sideId(game, "Blues"), blues);
        }

        private String confirm(int reds, int blues) {
            return LeagueTestFixtures.confirm(
                    gameId, leagues.sideId(gameId, "Reds"), reds, leagues.sideId(gameId, "Blues"), blues);
        }

        private void hasStatus(String status) {
            ResultsThatWaitIntegrationTest.this.hasStatus(gameId, status);
        }

        private void change(String name, String call) {
            ResultsThatWaitIntegrationTest.change(person(name), call);
        }

        private void playsFor(String name, String teamId) {
            leagues.addPlayerToTeam(
                    teamId, leagues.memberId(leagueId, person(name).id()));
        }

        private void captains(String name, String teamId) {
            leagues.rosterAndCaptain(
                    teamId,
                    leagues.memberId(leagueId, person(name).id()),
                    person(name).id());
        }
    }

    @Nested
    class Elsewhere {

        private Account organizer;
        private Account player;

        @BeforeEach
        void twoPeople() {
            organizer = account("waits-organizer");
            player = account("waits-player");
        }

        @ParameterizedTest
        @CsvSource({
            "SCHEDULED, 1, false",
            "SCHEDULED, -1, true",
            "IN_PROGRESS, -1, true",
            "COMPLETE, -1, false",
            "CANCELLED, -1, false",
        })
        void aGameThatWasNotEnded_waitsForWhoeverRunsIt(String status, int hoursUntilTheStart, boolean isListed) {
            String gameId = createdGame(organizer, createGame(BASKETBALL, "PUBLIC", Duration.ofDays(1), null));
            change(player, sayIn(gameId));
            rosters.startIn(gameId, Duration.ofHours(hoursUntilTheStart));
            hasStatus(gameId, status);

            assertThat(waitingFor(organizer)).isEqualTo(isListed ? List.of(gameId) : List.of());
            assertThat(waitingFor(player)).isEmpty();
            assertThat(stepOf(organizer, gameId)).isEqualTo(isListed ? "ENTER" : null);
            assertThat(stepOf(player, gameId)).isNull();
            if (isListed) {
                assertThat(can(organizer, gameId, "UPDATE")).isTrue();
            }
            assertThat(can(player, gameId, "UPDATE")).isFalse();
        }

        @Test
        void anEditor_isAskedLikeTheOwner() {
            String gameId = createdGame(organizer, createGame(BASKETBALL, "PUBLIC", Duration.ofDays(1), null));
            rosters.letTheStartPass(gameId);
            GameRolesByHand.makeEditor(jdbcTemplate, gameId, player.id());

            assertThat(waitingFor(player)).containsExactly(gameId);
            assertThat(can(player, gameId, "UPDATE")).isTrue();
        }

        @Test
        void aGroupsGame_waitsForItsAdminsAndItsOwner_andNotForWhoeverOnlyPlays() {
            GroupTestFixtures groups = new GroupTestFixtures(organizer.tester());
            String groupId = groups.createGroup("Waits");
            Account owner = account("waits-owner");
            groups.addMember(groupId, player.tester(), player.id());
            groups.addMember(groupId, owner.tester(), owner.id());
            groups.changeRole(groupId, owner.id(), "ADMIN");
            String gameId = createdGame(
                    owner,
                    createGame(BASKETBALL, "PUBLIC", Duration.ofDays(1), null)
                            .replace("visibility: PUBLIC", "groupId: " + groupId));
            groups.changeRole(groupId, owner.id(), "MEMBER");
            change(player, sayIn(gameId));
            rosters.letTheStartPass(gameId);

            assertThat(waitingFor(organizer)).containsExactly(gameId);
            assertThat(waitingFor(owner)).containsExactly(gameId);
            assertThat(waitingFor(player)).isEmpty();

            groups.removeMember(groupId, owner.id());
            assertThat(waitingFor(owner)).isEmpty();
            assertThat(can(owner, gameId, "UPDATE")).isFalse();

            jdbcTemplate.update("UPDATE community SET archived_at = now() WHERE id = ?", Long.valueOf(groupId));
            assertThat(waitingFor(organizer)).isEmpty();
            assertThat(can(organizer, gameId, "UPDATE")).isFalse();
        }
    }

    private void hasStatus(String gameId, String status) {
        jdbcTemplate.update("UPDATE game SET game_status = ? WHERE id = ?", status, Long.valueOf(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private static boolean can(Account person, String gameId, String action) {
        Map<String, Object> game =
                field(body(person, "{ game(id: %s) { can(action: %s) } }".formatted(gameId, action)), "game");
        return (boolean) game.get("can");
    }

    private static String stepOf(Account person, String gameId) {
        return (String) field(body(person, "{ game(id: %s) { viewerScoreStep } }".formatted(gameId)), "game")
                .get("viewerScoreStep");
    }

    private static List<String> waitingFor(Account person) {
        return idsIn(page(person.tester(), "first: 20"));
    }

    private static Map<String, Object> page(GraphQlTester reader, String cut) {
        return reader.document("""
                        { games(input: { resultWaitsForMe: true }, sort: [{ field: START_DATE, direction: DESC }], %s) {
                          edges { node { id } } pageInfo { endCursor }
                        } }
                        """.formatted(cut))
                .execute()
                .path("games")
                .entity(MAP)
                .get();
    }

    private static List<String> idsIn(Map<String, Object> page) {
        return listOf(page.get("edges")).stream()
                .map(edge -> (String) map(edge.get("node")).get("id"))
                .toList();
    }
}
