package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ResultOfALeagueGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REFUSED = "RefusedError";
    private static final String NO_RESULT = "none";

    private Account admin;
    private Account adminWhoPlays;
    private Account scorekeeper;
    private Account redsCaptain;
    private Account redsPlayer;
    private Account bluesCaptain;
    private Account bluesPlayer;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;
    private String gameId;
    private String reds;
    private String blues;

    @BeforeEach
    void aGameOfTheRedsAndTheBluesThatHasBegun() {
        admin = account("result-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Result Org"), "Result League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        redsId = leagues.createTeam(seasonId, "Reds");
        bluesId = leagues.createTeam(seasonId, "Blues");
        adminWhoPlays = memberOfTheLeague("result-admin-who-plays");
        scorekeeper = memberOfTheLeague("result-scorekeeper");
        redsCaptain = memberOfTheLeague("result-reds-captain");
        redsPlayer = memberOfTheLeague("result-reds-player");
        bluesCaptain = memberOfTheLeague("result-blues-captain");
        bluesPlayer = memberOfTheLeague("result-blues-player");
        leagues.changeRole(leagueId, adminWhoPlays.id(), "ADMIN");
        leagues.changeRole(leagueId, scorekeeper.id(), "SCOREKEEPER");
        captains(redsCaptain, redsId);
        captains(bluesCaptain, bluesId);
        playsFor(adminWhoPlays, redsId);
        playsFor(redsPlayer, redsId);
        playsFor(bluesPlayer, bluesId);
        aNewGame();
    }

    @Nested
    class SendingAScore {

        @Test
        void fromAnAdmin_countsAtOnce() {
            change(admin, report(3, 1));

            assertGame("COMPLETE", "FINAL", "3-1", "Reds");
            assertThat(history()).containsExactly("SCORE_SET none 3-1");
            assertThat(standings()).containsExactly("Reds 1-0-0", "Blues 0-1-0");
        }

        @Test
        void fromAScorekeeperOnARoster_waits() {
            playsFor(scorekeeper, redsId);

            change(scorekeeper, report(3, 1));

            assertGame("COMPLETE", "NOT_CONFIRMED", "3-1", "Reds");
            assertThat(reportedSide()).isEqualTo(Long.valueOf(reds));
        }

        @Test
        void fromAPlayer_waits_andDoesNotCountInTheTable() {
            change(redsPlayer, report(3, 1));

            assertGame("COMPLETE", "NOT_CONFIRMED", "3-1", "Reds");
            assertThat(reportedSide()).isEqualTo(Long.valueOf(reds));
            assertThat(history()).containsExactly("RESULT_SENT none 3-1");
            assertThat(standings()).containsExactly("Blues 0-0-0", "Reds 0-0-0");
        }

        @Test
        void theSameAgainFromTheSameTeam_changesNothing() {
            change(redsPlayer, report(3, 1));
            Map<String, Object> before = resultRow();

            change(redsCaptain, report(3, 1));

            assertThat(resultRow()).isEqualTo(before);
            assertThat(history()).hasSize(1);
        }

        @Test
        void anotherOneFromTheSameTeam_takesItsPlace() {
            change(redsPlayer, report(3, 1));

            change(redsCaptain, report(4, 1));

            assertGame("COMPLETE", "NOT_CONFIRMED", "4-1", "Reds");
            assertThat(resultRow())
                    .containsEntry("reported_by_id", redsCaptain.id())
                    .containsEntry("objected_at", null);
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_SENT 3-1 4-1");
        }

        @Test
        void theSameFromAPlayerOfTheOtherTeam_changesNothing() {
            change(redsPlayer, report(3, 1));
            Map<String, Object> before = resultRow();

            change(bluesPlayer, report(3, 1));

            assertThat(resultRow()).isEqualTo(before);
            assertThat(history()).hasSize(1);
        }

        @Test
        void theSameFromTheOtherCaptain_confirmsIt() {
            change(redsPlayer, report(3, 1));

            change(bluesCaptain, report(3, 1));

            assertGame("COMPLETE", "FINAL", "3-1", "Reds");
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_CONFIRMED none 3-1");
        }

        @Test
        void anotherOneFromTheOtherTeam_waitsInItsPlace_andIsAnObjection() {
            change(redsPlayer, report(3, 1));

            change(bluesPlayer, report(1, 3));

            assertGame("COMPLETE", "NOT_CONFIRMED", "1-3", "Blues");
            assertThat(reportedSide()).isEqualTo(Long.valueOf(blues));
            assertThat(objectedAt()).isNotNull();
            assertThat(mutationTypename(bluesCaptain, confirm(1, 3))).isEqualTo(REFUSED);
            change(redsCaptain, confirm(1, 3));
        }

        @Test
        void fromAPlayerOfBothTeams_isOfTheFirst_andOfTheOneTheyCaptain() {
            playsFor(bluesPlayer, redsId);
            change(bluesPlayer, report(3, 1));
            assertThat(reportedSide()).isEqualTo(Long.valueOf(reds));

            aNewGame();
            playsFor(bluesCaptain, redsId);
            change(bluesCaptain, report(3, 1));
            assertThat(reportedSide()).isEqualTo(Long.valueOf(blues));
        }

        @Test
        void onceConfirmed_onlyAnAdminCorrectsIt_andTheTableFollows() {
            change(admin, report(3, 1));

            assertThat(mutationTypename(redsCaptain, report(5, 1))).isEqualTo(REFUSED);
            assertThat(mutationTypename(scorekeeper, report(5, 1))).isEqualTo(REFUSED);

            change(adminWhoPlays, report(0, 1));
            assertGame("COMPLETE", "FINAL", "0-1", "Blues");
            assertThat(standings()).containsExactly("Blues 1-0-0", "Reds 0-1-0");

            change(admin, report(2, 2));
            assertGame("COMPLETE", "FINAL", "2-2", null);
            assertThat(standings()).containsExactly("Blues 0-0-1", "Reds 0-0-1");
            assertThat(history()).containsExactly("SCORE_SET none 3-1", "SCORE_SET 3-1 0-1", "SCORE_SET 0-1 2-2");
        }

        @Test
        void theSameAgainOnceConfirmed_changesNothing_andAnotherOneIsRefused() {
            change(redsPlayer, report(3, 1));
            change(scorekeeper, confirm(3, 1));
            List<Long> told = toldWith("GAME_RESULT_CONFIRMED");
            Map<String, Object> before = resultRow();

            change(adminWhoPlays, report(3, 1));
            for (Account again : List.of(redsPlayer, redsCaptain, bluesCaptain, scorekeeper)) {
                change(again, report(3, 1));
                assertThat(mutationTypename(again, report(4, 1))).isEqualTo(REFUSED);
            }

            assertThat(resultRow()).isEqualTo(before);
            assertThat(history()).hasSize(2);
            assertThat(told).isNotEmpty();
            assertThat(toldWith("GAME_RESULT_CONFIRMED")).isEqualTo(told);
        }

        @Test
        void theSameAgainOnceTheLeagueIsArchived_isRefused() {
            change(admin, report(3, 1));
            change(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

            for (Account again : List.of(admin, redsPlayer, scorekeeper)) {
                assertThat(mutationTypename(again, report(3, 1))).isEqualTo(REFUSED);
            }
        }

        @Test
        void aGameThatHasNotBegun_isCancelled_orWasForfeited_takesNone() {
            gameId = leagues.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
            nameTheSides();
            assertThat(mutationTypename(admin, report(3, 1))).isEqualTo(REFUSED);

            change(admin, "cancelGame(input: { gameId: %s })".formatted(gameId));
            assertThat(mutationTypename(admin, report(3, 1))).isEqualTo(REFUSED);
            assertGame("CANCELLED", NO_RESULT, "none", null);

            aNewGame();
            change(admin, forfeit(reds));
            assertThat(mutationTypename(admin, report(3, 1))).isEqualTo(REFUSED);
        }

        @Test
        void withoutTheTotalsOfBothTeams_orOutOfRange_isNotAccepted() {
            String of = "reportGameResult(input: { gameId: %s, totals: [%s] })";

            assertThat(mutationTypename(admin, of.formatted(gameId, ""))).isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, of.formatted(gameId, "{ sideId: %s, total: 3 }".formatted(reds))))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, LeagueTestFixtures.report(gameId, reds, 3, reds, 1)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, report(1000, 1))).isEqualTo("InputError");
            assertGame("SCHEDULED", NO_RESULT, "none", null);
        }

        @Test
        void tenInOneGameADay_andTheOtherTeamIsNotStopped() {
            for (int total = 1; total <= 10; total++) {
                change(redsPlayer, report(total, 0));
            }

            assertThat(mutationTypename(redsPlayer, report(11, 0))).isEqualTo("RateLimitedError");
            assertGame("COMPLETE", "NOT_CONFIRMED", "10-0", "Reds");
            change(bluesPlayer, report(0, 1));
        }

        @Test
        void aRunningGame_ends() {
            change(admin, "startGame(input: { id: %s })".formatted(gameId));

            change(redsPlayer, report(3, 1));

            assertThat(jdbcTemplate.queryForObject(
                            "SELECT ended_at >= started_at FROM game WHERE id = ?",
                            Boolean.class,
                            Long.valueOf(gameId)))
                    .isTrue();
        }
    }

    @Nested
    class Confirming {

        @Test
        void byTheOtherCaptain_counts() {
            change(redsPlayer, report(3, 1));

            change(bluesCaptain, confirm(3, 1));

            assertGame("COMPLETE", "FINAL", "3-1", "Reds");
            assertThat(resultRow()).containsEntry("confirmed_by_id", bluesCaptain.id());
            assertThat(standings()).containsExactly("Reds 1-0-0", "Blues 0-1-0");
        }

        @Test
        void aTie_hasNoWinner() {
            change(redsPlayer, report(2, 2));

            change(bluesCaptain, confirm(2, 2));

            assertGame("COMPLETE", "FINAL", "2-2", null);
        }

        @Test
        void anotherScoreThanTheOneTheySaw_isRefused() {
            change(redsPlayer, report(3, 1));
            change(redsPlayer, report(4, 1));

            assertThat(mutationTypename(bluesCaptain, confirm(3, 1))).isEqualTo(REFUSED);

            assertGame("COMPLETE", "NOT_CONFIRMED", "4-1", "Reds");
        }

        @Test
        void beforeAScoreWasSent_isRefused() {
            assertThat(mutationTypename(admin, confirm(3, 1))).isEqualTo(REFUSED);
        }

        @Test
        void theSameScoreAgain_changesNothing_andAnotherOneIsRefused() {
            change(redsPlayer, report(3, 1));
            change(scorekeeper, confirm(3, 1));
            List<Long> told = toldWith("GAME_RESULT_CONFIRMED");
            Map<String, Object> before = resultRow();

            for (Account again : List.of(scorekeeper, bluesCaptain, admin)) {
                change(again, confirm(3, 1));
                assertThat(mutationTypename(again, confirm(4, 1))).isEqualTo(REFUSED);
            }

            assertThat(resultRow()).isEqualTo(before);
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_CONFIRMED none 3-1");
            assertThat(told).isNotEmpty();
            assertThat(toldWith("GAME_RESULT_CONFIRMED")).isEqualTo(told);
        }

        @Test
        void aForfeit_isRefused() {
            change(admin, forfeit(reds));

            assertThat(mutationTypename(
                            admin, "confirmGameResult(input: { gameId: %s, totals: [] })".formatted(gameId)))
                    .isEqualTo(REFUSED);
        }
    }

    @Nested
    class TakingAwayAScoreThatWaits {

        @Test
        void byAnObjection_theGameAwaitsAScoreAgain_andTheObjectionStays() {
            change(redsPlayer, report(3, 1));

            change(bluesPlayer, "disputeGameResult(input: { gameId: %s, note: \"It was 1:3\" })".formatted(gameId));

            assertGame("SCHEDULED", NO_RESULT, "none", null);
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_OBJECTED 3-1 none It was 1:3");
            change(redsPlayer, report(3, 1));
            assertThat(objectedAt()).isNotNull();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void whoSentIt_orTheirCaptain_takesItBack(boolean theCaptain) {
            change(redsPlayer, report(3, 1));
            assertThat(mutationTypename(bluesCaptain, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);

            change(theCaptain ? redsCaptain : redsPlayer, LeagueTestFixtures.withdraw(gameId));

            assertGame("SCHEDULED", NO_RESULT, "none", null);
            assertThat(resultRows()).isZero();
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_TAKEN_BACK 3-1 none");
        }

        @Test
        void takenBackTwice_changesNothingTheSecondTime() {
            change(redsPlayer, report(3, 1));
            change(redsPlayer, LeagueTestFixtures.withdraw(gameId));

            change(redsPlayer, LeagueTestFixtures.withdraw(gameId));
            change(redsCaptain, LeagueTestFixtures.withdraw(gameId));

            assertGame("SCHEDULED", NO_RESULT, "none", null);
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "RESULT_TAKEN_BACK 3-1 none");
        }

        @Test
        void whileAScoreIsCounted_orOnceCancelled_nothingIsTakenBack() {
            change(admin, "startGame(input: { id: %s })".formatted(gameId));
            assertThat(savePoints(admin.tester(), gameId, reds, 1, blues, 0)).isEqualTo("SaveGameScoreResponse");
            assertThat(mutationTypename(redsPlayer, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(gameId)))
                    .isEqualTo(REFUSED);

            change(admin, "endGame(input: { id: %s })".formatted(gameId));
            assertThat(mutationTypename(redsPlayer, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(gameId)))
                    .isEqualTo(REFUSED);

            aNewGame();
            change(admin, "cancelGame(input: { gameId: %s })".formatted(gameId));
            assertThat(mutationTypename(redsPlayer, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(gameId)))
                    .isEqualTo(REFUSED);
        }

        @Test
        void anObjectionWhenNothingWaits_orTakingBackOnceConfirmed_isRefused() {
            assertThat(mutationTypename(bluesCaptain, LeagueTestFixtures.dispute(gameId)))
                    .isEqualTo(REFUSED);
            change(redsPlayer, report(3, 1));
            change(bluesCaptain, confirm(3, 1));

            assertThat(mutationTypename(bluesCaptain, LeagueTestFixtures.dispute(gameId)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(redsPlayer, LeagueTestFixtures.withdraw(gameId)))
                    .isEqualTo(REFUSED);
        }

        @Test
        void anAdminWhoPlays_cannotGetRidOfAnObjection() {
            change(redsPlayer, report(3, 1));
            change(bluesPlayer, LeagueTestFixtures.dispute(gameId));
            Object objectedAt = objectedAt();
            change(adminWhoPlays, LeagueTestFixtures.reopen(gameId));
            assertThat(objectedAt()).isEqualTo(objectedAt);

            change(adminWhoPlays, forfeit(reds));
            change(adminWhoPlays, LeagueTestFixtures.reopen(gameId));
            assertThat(objectedAt()).isEqualTo(objectedAt);

            change(redsPlayer, report(3, 1));
            change(redsPlayer, LeagueTestFixtures.withdraw(gameId));
            assertThat(objectedAt()).isEqualTo(objectedAt);

            change(redsPlayer, report(3, 1));
            change(adminWhoPlays, LeagueTestFixtures.reopen(gameId));
            assertThat(objectedAt()).isEqualTo(objectedAt);
        }
    }

    @Nested
    class Reopening {

        @ParameterizedTest
        @CsvSource({
            "WAITING, false, SCHEDULED",
            "WAITING, true, COMPLETE",
            "CONFIRMED, false, SCHEDULED",
            "CONFIRMED, true, COMPLETE",
            "FORFEIT, false, SCHEDULED",
            "FORFEIT, true, COMPLETE"
        })
        void leavesAGameWithoutAResult(String from, boolean started, String status) {
            if (started) {
                change(admin, "startGame(input: { id: %s })".formatted(gameId));
            }
            switch (from) {
                case "WAITING" -> change(redsPlayer, report(3, 1));
                case "CONFIRMED" -> change(admin, report(3, 1));
                default -> change(admin, forfeit(reds));
            }

            change(admin, LeagueTestFixtures.reopen(gameId));

            assertGame(status, started ? "NOT_CONFIRMED" : NO_RESULT, "none", null);
            assertThat(resultRows()).isZero();
            String score = from.equals("FORFEIT") ? "none" : "3-1";
            assertThat(history().getLast()).isEqualTo("RESULT_REOPENED %s none Wrong score".formatted(score));
            assertThat(standings()).containsExactly("Blues 0-0-0", "Reds 0-0-0");
            change(redsPlayer, report(5, 2));
        }

        @Test
        void aSecondTime_changesNothing_andNobodyIsToldAgain() {
            change(admin, report(3, 1));
            change(admin, LeagueTestFixtures.reopen(gameId));
            List<Long> told = toldWith("GAME_RESULT_REOPENED");

            change(admin, LeagueTestFixtures.reopen(gameId));
            change(adminWhoPlays, LeagueTestFixtures.reopen(gameId));

            assertThat(history()).containsExactly("SCORE_SET none 3-1", "RESULT_REOPENED 3-1 none Wrong score");
            assertThat(told).containsExactlyInAnyOrder(redsCaptain.id(), bluesCaptain.id());
            assertThat(toldWith("GAME_RESULT_REOPENED")).isEqualTo(told);
        }
    }

    @Nested
    class Forfeiting {

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void theSameAgain_changesNothing_andAnotherOneIsRefused(boolean byBothTeams) {
            String winner = byBothTeams ? null : reds;
            change(admin, forfeit(winner));
            Map<String, Object> before = resultRow();
            List<Long> told = toldWith("GAME_FORFEITED");

            change(admin, forfeit(winner));
            change(adminWhoPlays, forfeit(winner));
            assertThat(mutationTypename(admin, forfeit(blues))).isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, forfeit(byBothTeams ? reds : null)))
                    .isEqualTo(REFUSED);

            assertThat(resultRow()).isEqualTo(before);
            assertThat(history()).hasSize(1);
            assertThat(told).isNotEmpty();
            assertThat(toldWith("GAME_FORFEITED")).isEqualTo(told);
        }

        @Test
        void takesTheScoreAway_andCountsForTheOtherTeam() {
            change(redsPlayer, report(3, 1));

            change(admin, forfeit(blues));

            assertGame("COMPLETE", "FORFEIT stated", "none", "Blues");
            assertThat(standings()).containsExactly("Blues 1-0-0", "Reds 0-1-0");
            assertThat(history()).containsExactly("RESULT_SENT none 3-1", "GAME_FORFEITED 3-1 none for Blues");
        }

        @Test
        void byBothTeams_isALossForBoth() {
            change(admin, forfeit(null));

            assertGame("COMPLETE", "FORFEIT stated", "none", null);
            assertThat(standings()).containsExactly("Blues 0-1-0", "Reds 0-1-0");
        }

        @Test
        void aSettledGame_orForATeamThatDoesNotPlay_isRefused() {
            assertThat(mutationTypename(admin, forfeit("999999999"))).isEqualTo(REFUSED);
            change(admin, report(3, 1));
            assertThat(mutationTypename(admin, forfeit(reds))).isEqualTo(REFUSED);
        }

        @Test
        void theSameAgain_onceTheLeagueIsArchived_isRefused() {
            change(admin, forfeit(reds));
            change(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

            assertThat(mutationTypename(admin, forfeit(reds))).isEqualTo(REFUSED);
        }
    }

    @Nested
    class ByHand {

        @Test
        void aLeagueGameIsNotClosed_norOpenedAgain() {
            change(redsPlayer, report(3, 1));
            assertThat(mutationTypename(admin, "finalizeGameResults(input: { id: %s })".formatted(gameId)))
                    .isEqualTo(REFUSED);

            change(bluesCaptain, confirm(3, 1));
            assertThat(mutationTypename(admin, "unfinalizeGameResults(input: { id: %s })".formatted(gameId)))
                    .isEqualTo(REFUSED);
        }

        @Test
        void itsScoreIsCountedWhileItIsPlayed_andNotAfterwards() {
            assertThat(savePoints(admin.tester(), gameId, reds, 1, blues, 0)).isEqualTo(REFUSED);

            change(admin, "startGame(input: { id: %s })".formatted(gameId));
            assertThat(savePoints(scorekeeper.tester(), gameId, reds, 1, blues, 0))
                    .isEqualTo("SaveGameScoreResponse");
            assertThat(history()).isEmpty();

            change(redsPlayer, report(3, 1));
            assertThat(savePoints(admin.tester(), gameId, reds, 5, blues, 0)).isEqualTo(REFUSED);
            assertGame("COMPLETE", "NOT_CONFIRMED", "3-1", "Reds");
        }

        @Test
        void aSettledGameIsNotDeleted_untilItIsReopened() {
            change(admin, report(3, 1));
            String delete = "deleteGame(input: { id: %s })".formatted(gameId);
            assertThat(mutationTypename(admin, delete)).isEqualTo(REFUSED);

            change(admin, LeagueTestFixtures.reopen(gameId));
            change(admin, delete);

            assertThat(history()).isEmpty();
        }

        @Test
        void aTeamThatSentAScore_isNotTakenOut() {
            change(redsPlayer, report(3, 1));

            assertThat(mutationTypename(admin, RosterMutations.removeSide(reds)))
                    .isEqualTo(REFUSED);

            assertGame("COMPLETE", "NOT_CONFIRMED", "3-1", "Reds");
        }
    }

    @Test
    void afterAnObjection_theNextScoreIsToldToTheOtherCaptain_andToTheAdmins() {
        change(redsPlayer, report(3, 1));
        assertThat(toldWith("GAME_RESULT_REPORTED")).containsExactly(bluesCaptain.id());
        change(bluesPlayer, LeagueTestFixtures.dispute(gameId));
        awaitEventPublicationsDrained();
        jdbcTemplate.update("DELETE FROM notification");

        change(redsPlayer, report(3, 1));

        assertThat(toldWith("GAME_RESULT_REPORTED"))
                .containsExactlyInAnyOrder(bluesCaptain.id(), admin.id(), adminWhoPlays.id());
    }

    @Test
    void whatTheResultIs_costsAListTheSame_howeverManyGames() {
        change(redsPlayer, report(3, 1));
        Statements one = cards(1, "result { state isStated } winnerSide { id }");
        for (int more = 0; more < 19; more++) {
            aNewGame();
            if (more % 3 == 0) {
                change(admin, forfeit(more % 2 == 0 ? reds : null));
            } else {
                change(more % 2 == 0 ? admin : redsPlayer, report(3, 1));
            }
        }

        Statements twenty = cards(20, "result { state isStated } winnerSide { id }");
        Statements without = cards(20, "gameStatus");

        assertThat(twenty.count()).as("%s\n%s", one, twenty).isEqualTo(one.count());
        assertThat(twenty.count() - without.count())
                .as("%s\n%s", without, twenty)
                .isEqualTo(6);
    }

    @Test
    void theScoreThatWaits_saysWhoSentIt_andWhetherTheTeamsDisagree_untilItIsConfirmed() {
        change(redsPlayer, report(3, 1));
        assertThat(waiting()).isEqualTo(Map.of("sentBy", Map.of("name", "Reds"), "isDisputed", false));

        change(bluesPlayer, report(1, 3));
        assertThat(waiting()).isEqualTo(Map.of("sentBy", Map.of("name", "Blues"), "isDisputed", true));

        change(redsCaptain, confirm(1, 3));
        assertThat(waiting()).isNull();
    }

    @Test
    void theScoresThatWait_costAListTheSame_howeverManyGames() {
        change(redsPlayer, report(3, 1));
        Statements one = cards(1, "result { waiting { sentBy { name } isDisputed countsAt } }");
        for (int more = 0; more < 19; more++) {
            aNewGame();
            change(more % 2 == 0 ? bluesPlayer : redsPlayer, report(3, 1));
        }

        Statements twenty = cards(20, "result { waiting { sentBy { name } isDisputed countsAt } }");
        Statements without = cards(20, "result { state }");

        assertThat(twenty.count()).as("%s\n%s", one, twenty).isEqualTo(one.count());
        assertThat(twenty.count() - without.count())
                .as("%s\n%s", without, twenty)
                .isEqualTo(5);
    }

    private Map<String, Object> waiting() {
        Map<String, Object> game = field(body(bluesPlayer, """
                        { game(id: %s) { result { waiting { sentBy { name } isDisputed } } } }
                        """.formatted(gameId)), "game");
        return map(map(game.get("result")).get("waiting"));
    }

    private Statements cards(int games, String asked) {
        return StatementCounter.preparedStatements(() -> bluesPlayer
                .tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { games(first: 20) { edges { node { id %s } } } } } }
                        """.formatted(leagueId, seasonId, asked))
                .execute()
                .path("league.season.games.edges[*].node.id")
                .entityList(String.class)
                .hasSize(games));
    }

    private void assertGame(String status, String result, String score, String winner) {
        Map<String, Object> game = field(body(bluesPlayer, """
                        { game(id: %s) {
                          gameStatus result { state isStated } winnerSide { name }
                          sides { name score { ... on PointsScore { points } } }
                        } }
                        """.formatted(gameId)), "game");
        Map<String, Object> shownResult = map(game.get("result"));
        Map<String, Object> shownWinner = map(game.get("winnerSide"));
        Map<Object, Object> points = listOf(game.get("sides")).stream()
                .filter(side -> side.get("score") != null)
                .collect(Collectors.toMap(
                        side -> side.get("name"), side -> map(side.get("score")).get("points")));
        assertThat(List.of(
                        game.get("gameStatus"),
                        shownResult == null
                                ? NO_RESULT
                                : shownResult.get("state")
                                        + (Boolean.TRUE.equals(shownResult.get("isStated")) ? " stated" : ""),
                        points.isEmpty() ? "none" : points.get("Reds") + "-" + points.get("Blues"),
                        shownWinner == null ? "nobody" : shownWinner.get("name")))
                .containsExactly(status, result, score, Objects.requireNonNullElse(winner, "nobody"));
    }

    private List<String> history() {
        return jdbcTemplate.queryForList("""
                SELECT concat_ws(' ', c.action, coalesce(array_to_string(c.score_before, '-'), 'none'),
                    coalesce(array_to_string(c.score_after, '-'), 'none'), 'for ' || t.name, c.note)
                FROM game_change c
                LEFT JOIN game_side s ON s.id = c.side_id LEFT JOIN league_team t ON t.id = s.league_team_id
                WHERE c.game_id = ? ORDER BY c.id
                """, String.class, Long.valueOf(gameId));
    }

    private List<String> standings() {
        List<Map<String, Object>> rows = admin.tester()
                .document("""
                        { league(idOrSlug: %s) { season(id: %s) { tables { rows { team { name } wins losses ties } } } } }
                        """.formatted(leagueId, seasonId))
                .execute()
                .path("league.season.tables[0].rows")
                .entityList(MAP)
                .get();
        return rows.stream()
                .map(row -> "%s %s-%s-%s"
                        .formatted(
                                map(row.get("team")).get("name"), row.get("wins"), row.get("losses"), row.get("ties")))
                .toList();
    }

    private Map<String, Object> resultRow() {
        return jdbcTemplate.queryForMap("SELECT * FROM game_result WHERE id = ?", Long.valueOf(gameId));
    }

    private int resultRows() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_result WHERE id = ?", Integer.class, Long.valueOf(gameId));
    }

    private Object reportedSide() {
        return resultRow().get("reported_side_id");
    }

    private Object objectedAt() {
        return resultRow().get("objected_at");
    }

    private void aNewGame() {
        gameId = leagues.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        nameTheSides();
    }

    private void nameTheSides() {
        reds = leagues.sideId(gameId, "Reds");
        blues = leagues.sideId(gameId, "Blues");
    }

    private String report(int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.report(gameId, reds, redsTotal, blues, bluesTotal);
    }

    private String confirm(int redsTotal, int bluesTotal) {
        return LeagueTestFixtures.confirm(gameId, reds, redsTotal, blues, bluesTotal);
    }

    private String forfeit(String winner) {
        return LeagueTestFixtures.forfeit(gameId, winner);
    }

    private Account memberOfTheLeague(String sub) {
        Account person = account(sub);
        leagues.addMember(leagueId, person.tester(), person.id());
        return person;
    }

    private void playsFor(Account person, String teamId) {
        leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, person.id()));
    }

    private void captains(Account person, String teamId) {
        leagues.rosterAndCaptain(teamId, leagues.memberId(leagueId, person.id()), person.id());
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
