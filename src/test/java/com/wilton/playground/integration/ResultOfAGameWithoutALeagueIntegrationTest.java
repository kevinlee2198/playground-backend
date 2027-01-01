package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class ResultOfAGameWithoutALeagueIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account owner;
    private Sides sides;

    @BeforeEach
    void aGameThatHasBegun() {
        owner = account("friendly-result-owner");
        sides = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
    }

    @Test
    void aGameNobodyHasClosed_hasNoResult() {
        assertThat(shown()).containsExactly("SCHEDULED", "no result", "nobody");

        change("startGame(input: { id: %s })");
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));

        assertThat(shown()).containsExactly("IN_PROGRESS", "no result", "nobody");
        assertThat(history()).isEmpty();
    }

    @Test
    void anEnteredScore_isFinal_andIsAChangeOfTheGame() {
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "Home");
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 21 }"));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(history()).containsExactly("SCORE_SET none 21-15", "SCORE_SET 21-15 21-21");
        assertThat(resultRows()).isZero();
    }

    @Test
    void aStatedWinner_isFinal_untilAScoreIsEntered() {
        change(theWinnerIs(sides.first()));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL stated", "Home");
        assertThat(resultRows()).isOne();
        change(theWinnerIs(sides.first()));
        change(saveGameScore(sides, "{ points: 15 }", "{ points: 21 }"));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "Away");
        assertThat(resultRows()).isZero();
        assertThat(history()).containsExactly("WINNER_STATED none none for Home", "SCORE_SET none 15-21");
    }

    @Test
    void aStatedWinner_takesTheScoreAway() {
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));

        change(theWinnerIs(sides.second()));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL stated", "Away");
        assertThat(rosters.pointsOfTeams(sides.first(), sides.second())).isEmpty();
        assertThat(history()).containsExactly("SCORE_SET none 21-15", "WINNER_STATED 21-15 none for Away");
    }

    @Test
    void nobodyCounted_leavesAGameWithoutAWinner() {
        change(theWinnerIs(sides.first()));

        change(theWinnerIs(null));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(resultRows()).isZero();
        assertThat(history()).containsExactly("WINNER_STATED none none for Home", "WINNER_STATED none none");
    }

    @Test
    void aGameClosedAndOpenedAgain_leavesNoRow_andNoChange() {
        change("startGame(input: { id: %s })");
        change("endGame(input: { id: %s })");
        change("finalizeGameResults(input: { id: %s })");
        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(mayReopen()).isTrue();

        change("unfinalizeGameResults(input: { id: %s })");

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(mayReopen()).isFalse();
        assertThat(resultRows()).isZero();
        assertThat(history()).isEmpty();
    }

    @Test
    void aClosedGame_letsNobodyJoinOrLeave_andSaysSoWithoutWaiting_untilItIsOpenedAgain() throws Exception {
        Account player = account("friendly-result-player");
        Account friend = account("friendly-result-friend");
        change(RosterMutations.addToTeam(sides.gameId(), sides.first(), player.id()));
        Long place = rosters.placeOf(sides.gameId(), player.id());
        String leaving = RosterMutations.removeAthletes(sides.gameId(), place);
        String changingTeams = RosterMutations.moveAthlete(place, sides.second());
        String joining = RosterMutations.addToTeam(sides.gameId(), sides.first(), friend.id());
        change(theWinnerIs(sides.first()));
        change("finalizeGameResults(input: { id: %s })");

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(
                        transactionManager, gameRepository, jdbcTemplate, Long.valueOf(sides.gameId()))) {
            gate.hold();

            assertThat(withoutWaiting(pool.submit(() -> mutationTypename(friend, joining)), "joining"))
                    .isEqualTo("RefusedError");
            assertThat(withoutWaiting(pool.submit(() -> mutationTypename(player, leaving)), "leaving"))
                    .isEqualTo("RefusedError");
        }

        assertRefused(player, changingTeams);
        change("unfinalizeGameResults(input: { id: %s })");
        assertThat(mutationTypename(player, changingTeams)).isEqualTo(RosterMutations.ATHLETE_MOVED);
        assertThat(mutationTypename(player, leaving)).isEqualTo(RosterMutations.ATHLETES_REMOVED);
    }

    @Test
    void aClosedGame_staysClosed_whenTheTeamThatWonIsTakenAway() {
        Account player = account("friendly-result-player");
        change(RosterMutations.addToTeam(sides.gameId(), sides.second(), player.id()));
        change(theWinnerIs(sides.first()));
        change("finalizeGameResults(input: { id: %s })");

        change(RosterMutations.removeSide(sides.first()));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(mayReopen()).isTrue();
        assertRefused(
                player, RosterMutations.removeAthletes(sides.gameId(), rosters.placeOf(sides.gameId(), player.id())));
    }

    @Test
    void aClosedSinglesGame_staysClosed_whenTheWinnerIsTakenOff() {
        sides = plannedSingles(owner, "tennis");
        change(theWinnerIs(sides.second()));
        change("finalizeGameResults(input: { id: %s })");
        Long winnersPlace =
                rosters.placeOf(sides.gameId(), account("planned-opponent").id());

        change(RosterMutations.removeAthletes(sides.gameId(), winnersPlace));

        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "nobody");
        assertThat(mayReopen()).isTrue();
    }

    private boolean mayReopen() {
        return (boolean) field(
                        body(owner, "{ game(id: %s) { can(action: UNFINALIZE_RESULTS) } }".formatted(sides.gameId())),
                        "game")
                .get("can");
    }

    @Test
    void aTeamOfAnotherGame_orAGameAhead_isRefused() {
        Sides ahead = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        rosters.startIn(ahead.gameId(), Duration.ofDays(3));

        assertRefused(owner, theWinnerIs(ahead.first()));
        assertRefused(owner, saveGameScore(ahead, "{ points: 21 }", "{ points: 15 }"));
        assertThat(shown()).containsExactly("SCHEDULED", "no result", "nobody");
    }

    @Test
    void theActsOfALeague_areRefused() {
        change(saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));

        for (String call : List.of(
                LeagueTestFixtures.report(sides.gameId(), sides.first(), 3, sides.second(), 1),
                LeagueTestFixtures.confirm(sides.gameId(), sides.first(), 21, sides.second(), 15),
                LeagueTestFixtures.reopen(sides.gameId()),
                LeagueTestFixtures.forfeit(sides.gameId(), sides.first()))) {
            assertRefused(owner, call);
        }
        assertThat(shown()).containsExactly("COMPLETE", "FINAL", "Home");
    }

    private void change(String call) {
        assertThat(mutationTypename(owner, call.contains("%s") ? call.formatted(sides.gameId()) : call))
                .endsWith("Response");
    }

    private String theWinnerIs(Long sideId) {
        return "recordGameWithoutScore(input: { gameId: %s, winnerSideId: %s })".formatted(sides.gameId(), sideId);
    }

    private List<String> shown() {
        Map<String, Object> game = field(body(owner, """
                        { game(id: %s) { gameStatus result { state isStated } winnerSide { name } } }
                        """.formatted(sides.gameId())), "game");
        Map<String, Object> result = map(game.get("result"));
        Map<String, Object> winner = map(game.get("winnerSide"));
        return List.of(
                (String) game.get("gameStatus"),
                result == null
                        ? "no result"
                        : result.get("state") + (Boolean.TRUE.equals(result.get("isStated")) ? " stated" : ""),
                winner == null ? "nobody" : (String) winner.get("name"));
    }

    private int resultRows() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_result WHERE id = ?", Integer.class, Long.valueOf(sides.gameId()));
    }

    private List<String> history() {
        return jdbcTemplate.queryForList("""
                SELECT concat_ws(' ', c.action, coalesce(array_to_string(c.score_before, '-'), 'none'),
                    coalesce(array_to_string(c.score_after, '-'), 'none'), 'for ' || s.name)
                FROM game_change c LEFT JOIN game_side s ON s.id = c.side_id
                WHERE c.game_id = ? ORDER BY c.id
                """, String.class, Long.valueOf(sides.gameId()));
    }
}
