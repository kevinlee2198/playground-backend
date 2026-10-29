package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameFinalizationHook;
import jakarta.persistence.EntityManager;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A hook that throws aborts the unfinalize: the game stays FINALIZED and the league hook's work (clearing the
 * confirmation, writing the audit row) is rolled back with it.
 */
@Import(GameFinalizationHookRollbackIntegrationTest.FailingHook.class)
class GameFinalizationHookRollbackIntegrationTest extends AbstractIntegrationTest {

    @TestConfiguration
    static class FailingHook {

        static final Set<Long> FAIL_FOR = ConcurrentHashMap.newKeySet();

        /** Per game: whether the league hook's writes were already visible when this hook ran. */
        static final Map<Long, Boolean> LEAGUE_HOOK_RAN_FIRST = new ConcurrentHashMap<>();

        @Bean
        GameFinalizationHook failingHook(EntityManager entityManager, JdbcTemplate jdbcTemplate) {
            return (gameId, actorId) -> {
                if (!FAIL_FOR.contains(gameId)) {
                    return;
                }
                // Same transaction as the unfinalize: observe what the league hook wrote before failing.
                entityManager.flush();
                Boolean confirmationCleared = jdbcTemplate.queryForObject(
                        "select confirmed_at is null from game_result where id = ?", Boolean.class, gameId);
                Long auditRows = jdbcTemplate.queryForObject(
                        "select count(*) from game_result_audit where game_id = ? and action = 'UNFINALIZE'",
                        Long.class,
                        gameId);
                LEAGUE_HOOK_RAN_FIRST.put(gameId, Boolean.TRUE.equals(confirmationCleared) && auditRows == 1L);
                throw new IllegalStateException("hook failure");
            };
        }
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private LeagueTestFixtures fixtures;

    @BeforeEach
    void setUpUsers() {
        owner = authenticatedTester("hr-owner");
        provisionUser(owner);
        fixtures = new LeagueTestFixtures(owner);
    }

    @AfterEach
    void clearFailures() {
        FailingHook.FAIL_FOR.clear();
        FailingHook.LEAGUE_HOOK_RAN_FIRST.clear();
    }

    @Test
    void failingHook_rollsBackUnfinalize_andConfirmationSurvives() {
        String orgId = fixtures.createOrganization("Rollback Org");
        String leagueId = fixtures.createLeague(orgId, "Rollback League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        fixtures.reportWithScore(
                owner, gameId, fixtures.teamInstanceId(gameId, "Reds"), 3, fixtures.teamInstanceId(gameId, "Blues"), 1);
        owner.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
        FailingHook.FAIL_FOR.add(Long.valueOf(gameId));

        owner.document("""
                        mutation { unfinalizeGameResults(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "INTERNAL_ERROR".equals(String.valueOf(error.getErrorType())))
                .verify();

        Long id = Long.valueOf(gameId);
        assertThat(FailingHook.LEAGUE_HOOK_RAN_FIRST.get(id))
                .as("league hook ran before the failing hook")
                .isTrue();
        assertThat(jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, id))
                .isEqualTo("FINALIZED");
        assertThat(jdbcTemplate.queryForObject("select confirmed_at from game_result where id = ?", Object.class, id))
                .isNotNull();
        assertThat(jdbcTemplate.queryForObject(
                        "select confirmed_by_id from game_result where id = ?", Object.class, id))
                .isNotNull();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game_result_audit where game_id = ? and action = 'UNFINALIZE'",
                        Long.class,
                        id))
                .isZero();
    }
}
