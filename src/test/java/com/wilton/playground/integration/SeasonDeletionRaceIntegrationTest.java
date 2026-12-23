package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

    private HttpGraphQlTester admin;
    private Long seasonId;

    @BeforeEach
    void setUp() {
        admin = authenticatedTester("season-deletion-admin");
        provisionUser(admin);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        seasonId = Long.valueOf(leagues.createSeason(
                leagues.createLeague(leagues.createOrganization("Deletion Org"), "Deletion League", "PUBLIC")));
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
    void aSeasonDeletedWhileTheDeleteWaits_isReportedAsNotFound() throws Exception {
        String answer = deleteBehind(() -> {
            seasonRepository.deleteById(seasonId);
            seasonRepository.flush();
        });

        assertThat(answer).isEqualTo("SeasonNotFoundError");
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
