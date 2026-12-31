package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class SeasonDeletionRaceIntegrationTest extends AbstractIntegrationTest {

    private static final long WAITER_SECONDS = 15;

    @Autowired
    private SeasonRepository seasonRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GameRepository gameRepository;

    private HttpGraphQlTester admin;
    private LeagueTestFixtures leagues;
    private Long seasonId;
    private String homeTeamId;
    private String awayTeamId;
    private String homeSideId;
    private String awaySideId;

    @BeforeEach
    void setUp() {
        admin = authenticatedTester("season-deletion-admin");
        provisionUser(admin);
        leagues = new LeagueTestFixtures(admin);
        String leagueId = leagues.createLeague(leagues.createOrganization("Deletion Org"), "Deletion League", "PUBLIC");
        String season = leagues.createSeason(leagueId);
        seasonId = Long.valueOf(season);
        homeTeamId = leagues.createTeam(season, "Home");
        awayTeamId = leagues.createTeam(season, "Away");
    }

    @Test
    void aStatusChangeSavedWhileTheDeleteWaits_doesNotFailTheDelete() throws Exception {
        String answer = deleteBehind(() -> {
            seasonRepository.findById(seasonId).orElseThrow().setStatus(SeasonStatus.COMPLETED);
            seasonRepository.flush();
        });

        assertThat(answer).isEqualTo("DeleteSeasonResponse");
        assertThat(seasonRepository.existsById(seasonId)).isFalse();
    }

    @Test
    void aSeasonDeletedWhileTheDeleteWaits_isRefused() throws Exception {
        String answer = deleteBehind(() -> {
            seasonRepository.deleteById(seasonId);
            seasonRepository.flush();
        });

        assertThat(answer).isEqualTo("RefusedError");
    }

    @Test
    void aGameScheduledBeforeTheDelete_goesWithTheSeason() throws Exception {
        assertThat(whileTheSeasonIsHeld(this::scheduleGame, this::deleteSeason))
                .containsExactly("CreateScheduledGameResponse", "DeleteSeasonResponse");

        assertThat(gameRows()).isZero();
    }

    @Test
    void aGameScheduledAfterTheDelete_isRefused_andNotKept() throws Exception {
        assertThat(whileTheSeasonIsHeld(this::deleteSeason, this::scheduleGame))
                .containsExactly("DeleteSeasonResponse", "SeasonNotFoundError");

        assertThat(gameRows()).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void aGamePlayedWhileTheDeleteWaits_keepsTheSeason(Play play) throws Exception {
        Long gameId = plannedGame();

        List<String> answers = whileTheGameIsHeld(gameId, () -> play(play, gameId), this::deleteSeason);

        assertThat(answers.getFirst()).endsWith("Response");
        assertThat(answers.getLast()).isEqualTo("RefusedError");
        assertThat(seasonRepository.existsById(seasonId)).isTrue();
        assertThat(gameRows()).isOne();
    }

    @ParameterizedTest
    @EnumSource
    void aGameThatGoesWithItsSeason_isNotPlayed(Play play) throws Exception {
        Long gameId = plannedGame();

        List<String> answers = whileTheGameIsHeld(gameId, this::deleteSeason, () -> play(play, gameId));

        assertThat(answers.getFirst()).isEqualTo("DeleteSeasonResponse");
        assertThat(answers.getLast()).endsWith("Error");
        assertThat(gameRows()).isZero();
    }

    private enum Play {
        START,
        REPORT,
        FORFEIT
    }

    private String play(Play play, Long gameId) {
        String call =
                switch (play) {
                    case START -> "startGame(input: { id: %d })".formatted(gameId);
                    case REPORT -> LeagueTestFixtures.report(gameId, homeSideId, 21, awaySideId, 15);
                    case FORFEIT ->
                        "forfeitGame(input: { gameId: %d, winnerSideId: %s })".formatted(gameId, homeSideId);
                };
        return admin.document("mutation { %s { __typename } }".formatted(call))
                .execute()
                .path(call.substring(0, call.indexOf('(')) + ".__typename")
                .entity(String.class)
                .get();
    }

    private Long plannedGame() {
        String gameId = leagues.scheduleGameThatHasBegun(seasonId.toString(), homeTeamId, awayTeamId, "PUBLIC");
        homeSideId = leagues.sideId(gameId, "Home");
        awaySideId = leagues.sideId(gameId, "Away");
        return Long.valueOf(gameId);
    }

    private List<String> whileTheGameIsHeld(Long gameId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private List<String> whileTheSeasonIsHeld(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "Season " + seasonId,
                () -> jdbc.queryForObject("select id from season where id = ? for update", Long.class, seasonId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String scheduleGame() {
        return admin.document("""
                        mutation { createScheduledGame(input: {
                          seasonId: %d, homeTeamId: %s, awayTeamId: %s, localStart: "2030-05-01T18:00"
                        }) { __typename } }
                        """.formatted(seasonId, homeTeamId, awayTeamId))
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .get();
    }

    private int gameRows() {
        return jdbc.queryForObject("select count(*) from game", Integer.class);
    }

    private String deleteBehind(Runnable seasonWrite) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        GameRowLockGate.holding(transactionManager, jdbc, "Season " + seasonId, seasonWrite)) {
            gate.hold();
            Future<String> answer = pool.submit(this::deleteSeason);
            gate.awaitWaiterOn("from season where id");
            gate.release();
            return answer.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
    }

    private String deleteSeason() {
        return admin.document("mutation { deleteSeason(seasonId: %d) { __typename } }".formatted(seasonId))
                .execute()
                .path("deleteSeason.__typename")
                .entity(String.class)
                .get();
    }
}
