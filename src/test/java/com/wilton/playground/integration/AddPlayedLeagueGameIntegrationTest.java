package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.job.UnansweredScoreJob;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class AddPlayedLeagueGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String ADDED = "AddPlayedLeagueGameResponse";
    private static final String REFUSED = "RefusedError";
    private static final String NOT_ACCEPTED = "InputError";
    private static final ZoneId LEAGUE_ZONE = ZoneId.of("America/New_York");
    private static final String REDS_WIN = "score: { home: 3, away: 1 }";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private GameResults gameResults;

    @Autowired
    private GameRepository gameRepository;

    private Account admin;
    private Account redsCaptain;
    private Account bluesCaptain;
    private Account redsPlayer;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String reds;
    private String blues;

    @BeforeEach
    void theRedsAndTheBlues() {
        admin = account("added-admin");
        redsCaptain = account("added-reds-captain");
        bluesCaptain = account("added-blues-captain");
        redsPlayer = account("added-reds-player");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Added Org"), "Added League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        reds = leagues.createTeam(seasonId, "Reds");
        blues = leagues.createTeam(seasonId, "Blues");
        captains(redsCaptain, reds);
        captains(bluesCaptain, blues);
        playsFor(joined(redsPlayer), reds);
    }

    @Nested
    class AnAdminsGame {

        @Test
        void countsAtOnce_withThePlayersOfBothTeams_eachToldOnce() {
            playsFor(redsCaptain, blues);

            String gameId = added(admin, game(REDS_WIN));

            assertThat(read(gameId, "origin gameStatus kind startDay result { state }"))
                    .containsEntry("origin", "LOGGED")
                    .containsEntry("gameStatus", "COMPLETE")
                    .containsEntry("kind", "REGULAR")
                    .containsEntry("startDay", yesterday().toString())
                    .containsEntry("result", Map.of("state", "FINAL"));
            assertThat(tables()).containsExactly("Reds 1-0, Blues 0-1");
            assertThat(playersOf(gameId, "Reds")).containsExactlyInAnyOrder(redsCaptain.id(), redsPlayer.id());
            assertThat(playersOf(gameId, "Blues")).containsExactly(bluesCaptain.id());
            assertThat(toldWith("GAME_RESULT_CONFIRMED"))
                    .containsExactlyInAnyOrder(redsCaptain.id(), redsPlayer.id(), bluesCaptain.id());
            assertThat(toldAbout(gameId)).isEqualTo(3);
        }

        @Test
        void wonByForfeit_countsAtOnce_andEachIsToldOnce() {
            String gameId = added(admin, game("forfeit: { winnerTeamId: %s }".formatted(blues)));

            assertThat(read(gameId, "result { state } winnerSide { name }"))
                    .containsEntry("result", Map.of("state", "FORFEIT"))
                    .containsEntry("winnerSide", Map.of("name", "Blues"));
            assertThat(tables()).containsExactly("Blues 1-0, Reds 0-1");
            assertThat(toldWith("GAME_FORFEITED"))
                    .containsExactlyInAnyOrder(redsCaptain.id(), redsPlayer.id(), bluesCaptain.id());
            assertThat(toldAbout(gameId)).isEqualTo(3);
        }

        @Test
        void forfeitedByBoth_hasNoWinner() {
            String gameId = added(admin, game("forfeit: {}"));

            assertThat(read(gameId, "result { state } winnerSide { name }"))
                    .containsEntry("result", Map.of("state", "FORFEIT"))
                    .containsEntry("winnerSide", null);
        }

        @Test
        void aPlayedFinal_leavesTheTableAsItWas() {
            added(admin, game(REDS_WIN, "kind: PLAYOFF"));

            assertThat(tables()).containsExactly("Blues 0-0, Reds 0-0");
        }

        @Test
        void betweenTwoDivisions_countsInBothTables() {
            LeagueTestFixtures.putInDivision(jdbcTemplate, reds, leagues.createDivision(seasonId, "North"));
            LeagueTestFixtures.putInDivision(jdbcTemplate, blues, leagues.createDivision(seasonId, "South"));

            added(admin, game(REDS_WIN));

            assertThat(tables()).containsExactly("Reds 1-0", "Blues 0-1");
        }

        @Test
        void ofASeasonThatIsOver_isAddedToo() {
            change(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));

            added(admin, game(REDS_WIN));

            assertThat(tables()).containsExactly("Reds 1-0, Blues 0-1");
        }

        @Test
        void sentAgain_isTheSameGame() {
            String call = game(REDS_WIN);

            assertThat(added(admin, call)).isEqualTo(added(admin, call));
            assertThat(tables()).containsExactly("Reds 1-0, Blues 0-1");
        }

        @Test
        void sentTwiceAtOnce_isTheSameGame() throws Exception {
            String call = game(REDS_WIN);

            List<String> ids = bothWhileTheSeasonIsHeld(() -> added(admin, call), () -> added(admin, call));

            assertThat(ids.getFirst()).isEqualTo(ids.getLast());
            assertThat(gamesOfTheSeason()).isOne();
        }

        @Test
        void settledAgain_putsNobodyBackOnATeam() {
            String gameId = added(admin, game(REDS_WIN));
            change(admin, LeagueTestFixtures.reopen(gameId));
            assertThat(read(gameId, "gameStatus result { state }"))
                    .containsEntry("gameStatus", "COMPLETE")
                    .containsEntry("result", Map.of("state", "NOT_CONFIRMED"));
            change(admin, rosters.takeOff(leagues.sideId(gameId, "Reds"), redsPlayer.id()));

            change(admin, report(gameId, 4, 1));

            assertThat(tables()).containsExactly("Reds 1-0, Blues 0-1");
            assertThat(playersOf(gameId, "Reds")).containsExactly(redsCaptain.id());
        }

        @Test
        void isSeenByWhoeverSeesTheLeaguesGames() {
            String hall = venue("Added Hall", 40.7, -74.0);
            String gameId = added(admin, game(REDS_WIN, "place: { venueId: %s }, court: \"Court 3\"".formatted(hall)));

            Account visitor = new Account(graphQlTester, null);
            assertThat(listed(visitor, "sportType: BASKETBALL")).containsExactly(gameId);
            assertThat(listed(visitor, "venueId: " + hall)).containsExactly(gameId);

            change(admin, "updateLeague(input: { leagueId: %s, visibility: UNLISTED })".formatted(leagueId));
            assertThat(listed(visitor, "sportType: BASKETBALL")).isEmpty();
            assertThat(listed(visitor, "venueId: " + hall)).isEmpty();
            assertThat(listed(redsPlayer, "myGames: true")).containsExactly(gameId);
        }
    }

    @Nested
    class NotAdded {

        @Test
        void byWhoeverNeitherRunsTheLeagueNorLeadsOneOfTheTeams() {
            Account scorekeeper = joined(account("added-scorekeeper"));
            leagues.changeRole(leagueId, scorekeeper.id(), "SCOREKEEPER");
            Account greensCaptain = account("added-greens-captain");
            captains(greensCaptain, leagues.createTeam(seasonId, "Greens"));

            for (Account person : List.of(scorekeeper, greensCaptain, redsPlayer, account("added-stranger"))) {
                assertThat(mutationTypename(person, game(REDS_WIN))).isEqualTo(REFUSED);
            }
            assertThat(gamesOfTheSeason()).isZero();
        }

        @Test
        void withATeamOfAnotherSeason_anArchivedOne_orAWinnerWhoDidNotPlay() {
            String elsewhere = leagues.createTeam(leagues.createSeason(leagueId, "Autumn"), "Reds of Autumn");
            String greens = leagues.createTeam(seasonId, "Greens");

            assertThat(mutationTypename(admin, game(reds, elsewhere, REDS_WIN, "")))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, game("forfeit: { winnerTeamId: %s }".formatted(greens))))
                    .isEqualTo(REFUSED);
            assertThat(gamesOfTheSeason()).isZero();

            added(admin, game(reds, greens, REDS_WIN, ""));
            change(admin, "deleteLeagueTeam(teamId: %s)".formatted(greens));
            assertThat(mutationTypename(admin, game(reds, greens, REDS_WIN, "")))
                    .isEqualTo(REFUSED);
            assertThat(gamesOfTheSeason()).isOne();
        }

        @Test
        void inAnArchivedLeague() {
            change(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

            assertThat(mutationTypename(admin, game(REDS_WIN))).isEqualTo(REFUSED);
        }

        @Test
        void againstItself_orOnADayThatIsAheadOrLongGone_orWithAScoreNobodyCanHave() {
            assertThat(mutationTypename(admin, game(reds, reds, REDS_WIN, ""))).isEqualTo(NOT_ACCEPTED);
            for (LocalDate day :
                    List.of(yesterday().plusDays(3), yesterday().minusYears(2).minusDays(1))) {
                assertThat(mutationTypename(admin, gameOn(day, reds, blues, REDS_WIN, "")))
                        .as("%s", day)
                        .isEqualTo(NOT_ACCEPTED);
            }
            assertThat(mutationTypename(admin, game("score: { home: -1, away: 1 }")))
                    .isEqualTo(NOT_ACCEPTED);
            assertThat(gamesOfTheSeason()).isZero();
        }
    }

    @Nested
    class ACaptainsGame {

        private static final String TO_CONFIRM = "CONFIRM";

        @Test
        void waitsForTheOtherCaptainOrAnAdmin_andStandsNowhereElseYet() {
            String gameId = added(redsCaptain, game(REDS_WIN));

            assertThat(readBy(redsCaptain, gameId, "result { state waiting { countsAt sentBy { name } } }"))
                    .containsEntry("result", Map.of("state", "NOT_CONFIRMED", "waiting", waitingScoreOf("Reds")));
            assertThat(tables()).containsExactly("Blues 0-0, Reds 0-0");
            assertThat(playersOf(gameId, "Reds")).isEmpty();
            assertThat(listed(redsPlayer, "userId: " + redsPlayer.id())).isEmpty();
            assertThat(feedOf(redsPlayer)).isEmpty();
            for (Account whoConfirms : List.of(bluesCaptain, admin)) {
                assertThat(stepOf(whoConfirms, gameId)).isEqualTo(TO_CONFIRM);
                assertThat(listed(whoConfirms, "resultWaitsForMe: true")).containsExactly(gameId);
                assertThat(canConfirm(whoConfirms, gameId)).isTrue();
            }
            for (Account whoDoesNot : List.of(redsCaptain, redsPlayer)) {
                assertThat(stepOf(whoDoesNot, gameId)).isNull();
                assertThat(listed(whoDoesNot, "resultWaitsForMe: true")).isEmpty();
                assertThat(canConfirm(whoDoesNot, gameId)).isFalse();
            }
            assertThat(toldWith("GAME_RESULT_REPORTED")).containsExactlyInAnyOrder(admin.id(), bluesCaptain.id());
            assertThat(toldAbout(gameId)).isEqualTo(2);
        }

        @Test
        void doesNotTellAVisitorWhoSentItsScore() {
            String gameId = added(redsCaptain, game(REDS_WIN));

            assertThat(
                            readBy(
                                    new Account(graphQlTester, null),
                                    gameId,
                                    "result { waiting { countsAt } } recording { recordedBy { id } } members(first: 5) { edges { cursor } }"))
                    .containsEntry("result", Collections.singletonMap("waiting", null))
                    .containsEntry("recording", Collections.singletonMap("recordedBy", null))
                    .containsEntry("members", Map.of("edges", List.of()));
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void confirmed_countsWithThePlayersOfBothTeams_eachToldOnce(boolean byAnAdmin) {
            String gameId = added(redsCaptain, game(REDS_WIN));

            change(byAnAdmin ? admin : bluesCaptain, confirm(gameId, 3, 1));

            assertThat(tables()).containsExactly("Reds 1-0, Blues 0-1");
            assertThat(playersOf(gameId, "Reds")).containsExactlyInAnyOrder(redsCaptain.id(), redsPlayer.id());
            assertThat(playersOf(gameId, "Blues")).containsExactly(bluesCaptain.id());
            assertThat(listed(redsPlayer, "userId: " + redsPlayer.id())).containsExactly(gameId);
            assertThat(feedOf(redsPlayer)).containsExactly(gameId);
            assertThat(toldWith("GAME_RESULT_CONFIRMED"))
                    .containsExactlyInAnyOrderElementsOf(
                            byAnAdmin
                                    ? List.of(redsCaptain.id(), redsPlayer.id(), bluesCaptain.id())
                                    : List.of(redsCaptain.id(), redsPlayer.id()));
        }

        @Test
        void isNeverConfirmedBySilence() {
            String gameId = added(redsCaptain, game(REDS_WIN));
            jdbcTemplate.update(
                    "UPDATE game_result SET reported_at = now() - INTERVAL '30 days' WHERE id = ?",
                    Long.valueOf(gameId));

            new UnansweredScoreJob(seasonService, gameResults).execute(null);

            assertThat(tables()).containsExactly("Blues 0-0, Reds 0-0");
        }

        @Test
        void objectedTo_staysWithoutAScore_forTheNextOne() {
            String gameId = added(redsCaptain, game(REDS_WIN));

            change(bluesCaptain, LeagueTestFixtures.dispute(gameId));

            assertThat(read(gameId, "gameStatus result { state }"))
                    .containsEntry("gameStatus", "COMPLETE")
                    .containsEntry("result", Map.of("state", "NOT_CONFIRMED"));
            change(redsCaptain, report(gameId, 2, 1));
            assertThat(stepOf(bluesCaptain, gameId)).isEqualTo(TO_CONFIRM);
        }

        @Test
        void playedLongAgo_isListedForTwoWeeksFromTheDayItWasAdded() {
            String gameId = added(redsCaptain, gameOn(yesterday().minusMonths(3), reds, blues, REDS_WIN, ""));
            assertThat(listed(bluesCaptain, "resultWaitsForMe: true")).containsExactly(gameId);

            jdbcTemplate.update(
                    "UPDATE game SET result_recorded_at = now() - INTERVAL '15 days' WHERE id = ?",
                    Long.valueOf(gameId));
            assertThat(listed(bluesCaptain, "resultWaitsForMe: true")).isEmpty();
            assertThat(listed(admin, "resultWaitsForMe: true")).isEmpty();
        }

        @Test
        void twoCaptainsAtOnce_haveTwoGamesThatWait() throws Exception {
            List<String> ids = bothWhileTheSeasonIsHeld(
                    () -> added(redsCaptain, game(REDS_WIN)), () -> added(bluesCaptain, game(REDS_WIN)));

            assertThat(ids).doesNotHaveDuplicates();
            assertThat(tables()).containsExactly("Blues 0-0, Reds 0-0");
            assertThat(listed(admin, "resultWaitsForMe: true")).containsExactlyInAnyOrderElementsOf(ids);
        }

        @Test
        void isRefusedOnceTheSeasonIsOver_andAsAForfeit() {
            assertThat(mutationTypename(redsCaptain, game("forfeit: { winnerTeamId: %s }".formatted(reds))))
                    .isEqualTo(REFUSED);
            change(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
            assertThat(mutationTypename(redsCaptain, game(REDS_WIN))).isEqualTo(REFUSED);
            assertThat(gamesOfTheSeason()).isZero();
        }

        @Test
        void isRefusedWhenTheSeasonEndsFirst() throws Exception {
            try (GameRowLockGate gate = holdingTheSeason()) {
                List<String> answers = gate.runInQueueOrder(
                        () -> mutationTypename(
                                admin,
                                "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId)),
                        () -> mutationTypename(redsCaptain, game(REDS_WIN)));

                assertThat(answers).containsExactly("SetSeasonStatusResponse", REFUSED);
            }
        }

        @Test
        void isLimitedToTwentyAnHour_andAnAdminsIsNot() {
            for (int i = 0; i < 20; i++) {
                added(redsCaptain, game(REDS_WIN));
            }
            assertThat(mutationTypename(redsCaptain, game(REDS_WIN))).isEqualTo("RateLimitedError");

            leagues.changeRole(leagueId, redsCaptain.id(), "ADMIN");
            added(redsCaptain, game(REDS_WIN));
        }
    }

    @Nested
    class TakenAway {

        @Test
        void byWhoeverAddedIt_whileItNeverCounted() {
            String waiting = added(redsCaptain, game(REDS_WIN));
            String objectedTo = added(redsCaptain, game(REDS_WIN));
            change(bluesCaptain, LeagueTestFixtures.dispute(objectedTo));

            for (String gameId : List.of(waiting, objectedTo)) {
                for (Account somebodyElse : List.of(bluesCaptain, redsPlayer)) {
                    assertThat(mayDelete(somebodyElse, gameId)).isFalse();
                    assertThat(mutationTypename(somebodyElse, delete(gameId))).isEqualTo(REFUSED);
                }
                assertThat(mayDelete(redsCaptain, gameId)).isTrue();
                change(redsCaptain, delete(gameId));
            }
            assertThat(gamesOfTheSeason()).isZero();
        }

        @Test
        void notByWhoeverAddedIt_onceItCounted_norWhenItWasReopened() {
            String gameId = added(redsCaptain, game(REDS_WIN));
            change(bluesCaptain, confirm(gameId, 3, 1));
            assertThat(mutationTypename(redsCaptain, delete(gameId))).isEqualTo(REFUSED);

            change(admin, LeagueTestFixtures.reopen(gameId));

            assertThat(mayDelete(redsCaptain, gameId)).isFalse();
            assertThat(mutationTypename(redsCaptain, delete(gameId))).isEqualTo(REFUSED);
            assertThat(mayDelete(admin, gameId)).isTrue();
        }

        @Test
        void notByWhoeverAddedIt_onceAnAdminSettledIt_alsoWhenItWasReopened() {
            String scored = added(redsCaptain, game(REDS_WIN));
            change(admin, report(scored, 4, 1));
            change(admin, LeagueTestFixtures.reopen(scored));
            String forfeited = added(redsCaptain, game(REDS_WIN));
            change(admin, LeagueTestFixtures.forfeit(forfeited, leagues.sideId(forfeited, "Blues")));
            change(admin, LeagueTestFixtures.reopen(forfeited));

            assertThat(List.of(scored, forfeited)).noneMatch(gameId -> mayDelete(redsCaptain, gameId));
        }

        @Test
        void notByACaptainWhoOwnsAPlannedGame() {
            String planned = leagues.scheduleGameThatHasBegun(seasonId, reds, blues, "PUBLIC");
            GameRolesByHand.makeOwner(jdbcTemplate, planned, redsCaptain.id());

            assertThat(mayDelete(redsCaptain, planned)).isFalse();
            assertThat(mutationTypename(redsCaptain, delete(planned))).isEqualTo(REFUSED);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whileItIsConfirmed_onlyTheFirstCounts(boolean confirmedFirst) throws Exception {
            String gameId = added(redsCaptain, game(REDS_WIN));
            String confirm = confirm(gameId, 3, 1);
            Callable<String> confirming = () -> mutationTypename(bluesCaptain, confirm);
            Callable<String> deleting = () -> mutationTypename(redsCaptain, delete(gameId));

            List<String> answers;
            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
                answers = confirmedFirst
                        ? gate.runInQueueOrder(confirming, deleting)
                        : gate.runInQueueOrder(deleting, confirming);
            }

            assertThat(answers)
                    .containsExactly(confirmedFirst ? "ConfirmGameResultResponse" : "DeleteGameResponse", REFUSED);
            assertThat(tables()).containsExactly(confirmedFirst ? "Reds 1-0, Blues 0-1" : "Blues 0-0, Reds 0-0");
        }

        private static String delete(String gameId) {
            return "deleteGame(input: { id: %s })".formatted(gameId);
        }

        private static boolean mayDelete(Account viewer, String gameId) {
            return (boolean) readBy(viewer, gameId, "can(action: DELETE)").get("can");
        }
    }

    private static LocalDate yesterday() {
        return LocalDate.now(LEAGUE_ZONE).minusDays(1);
    }

    private String game(String result) {
        return game(result, "");
    }

    private String game(String result, String extra) {
        return game(reds, blues, result, extra);
    }

    private String game(String home, String away, String result, String extra) {
        return gameOn(yesterday(), home, away, result, extra);
    }

    private String gameOn(LocalDate day, String home, String away, String result, String extra) {
        return """
                addPlayedLeagueGame(input: {
                  requestId: "%s", seasonId: %s, homeTeamId: %s, awayTeamId: %s, date: "%s", result: { %s } %s
                })""".formatted(UUID.randomUUID(), seasonId, home, away, day, result, extra);
    }

    private static String added(Account caller, String call) {
        Map<String, Object> answer = mutation(caller, call, "... on %s { game { id } }".formatted(ADDED));
        assertThat(answer).containsEntry("__typename", ADDED);
        return (String) map(answer.get("game")).get("id");
    }

    private List<String> bothWhileTheSeasonIsHeld(Callable<String> one, Callable<String> other) throws Exception {
        try (GameRowLockGate gate = holdingTheSeason()) {
            return gate.runBothAtOnceInAnyOrder(one, other);
        }
    }

    private GameRowLockGate holdingTheSeason() {
        return GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "season " + seasonId,
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM season WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(seasonId)));
    }

    private Map<String, Object> read(String gameId, String selection) {
        return readBy(admin, gameId, selection);
    }

    private static Map<String, Object> readBy(Account viewer, String gameId, String selection) {
        return field(body(viewer, "{ game(id: %s) { %s } }".formatted(gameId, selection)), "game");
    }

    private static Map<String, Object> waitingScoreOf(String team) {
        Map<String, Object> waiting = new HashMap<>();
        waiting.put("countsAt", null);
        waiting.put("sentBy", Map.of("name", team));
        return waiting;
    }

    private static Object stepOf(Account viewer, String gameId) {
        return readBy(viewer, gameId, "viewerScoreStep").get("viewerScoreStep");
    }

    private static boolean canConfirm(Account viewer, String gameId) {
        return (boolean) readBy(viewer, gameId, "can(action: CONFIRM_RESULT)").get("can");
    }

    private static List<String> listed(Account viewer, String filter) {
        return idsIn(viewer, "games", "games(input: { %s }, first: 30)".formatted(filter));
    }

    private static List<String> feedOf(Account viewer) {
        return idsIn(viewer, "followingActivityFeed", "followingActivityFeed(first: 30)");
    }

    private static List<String> idsIn(Account viewer, String name, String call) {
        return listOf(field(body(viewer, "{ %s { edges { node { id } } } }".formatted(call)), name)
                        .get("edges"))
                .stream()
                .map(edge -> (String) map(edge.get("node")).get("id"))
                .toList();
    }

    private List<Long> playersOf(String gameId, String team) {
        return rosterOf(leagues.sideId(gameId, team));
    }

    private int toldAbout(String gameId) {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM notification WHERE token_map ->> 'gameId' = ?", Integer.class, gameId);
    }

    private int gamesOfTheSeason() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game WHERE season_id = ?", Integer.class, Long.valueOf(seasonId));
    }

    private List<String> tables() {
        return admin
                .tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { tables { rows { team { name } wins losses } } } } }
                        """.formatted(leagueId, seasonId))
                .execute()
                .path("league.season.tables[*].rows")
                .entityList(List.class)
                .get()
                .stream()
                .map(rows -> listOf(rows).stream()
                        .map(row -> "%s %s-%s"
                                .formatted(map(row.get("team")).get("name"), row.get("wins"), row.get("losses")))
                        .collect(Collectors.joining(", ")))
                .toList();
    }

    private String report(String gameId, int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.report(
                gameId, leagues.sideId(gameId, "Reds"), redsTotal, leagues.sideId(gameId, "Blues"), bluesTotal);
    }

    private String confirm(String gameId, int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.confirm(
                gameId, leagues.sideId(gameId, "Reds"), redsTotal, leagues.sideId(gameId, "Blues"), bluesTotal);
    }

    private Account joined(Account person) {
        leagues.addMember(leagueId, person.tester(), person.id());
        return person;
    }

    private void playsFor(Account person, String teamId) {
        leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, person.id()));
    }

    private void captains(Account person, String teamId) {
        joined(person);
        leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, person.id()), person.id());
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
