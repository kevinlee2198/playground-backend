package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThatCode;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.core.repository.GameRepository;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.PlatformTransactionManager;

final class ArchiveRaceSupport {

    private static final String COMMUNITY_SHARE_LOCK = "from community where id = $1 for share";
    private static final String COMMUNITY_UPDATE = "from community where id = $1 for no key update";
    static final String LEAGUE_SHARE_LOCK = COMMUNITY_SHARE_LOCK;
    static final String GROUP_SHARE_LOCK = COMMUNITY_SHARE_LOCK;
    static final String ORGANIZATION_SHARE_LOCK = COMMUNITY_SHARE_LOCK;

    /** The row lock that an edit or an archive takes before it reads. */
    static final String LEAGUE_UPDATE = COMMUNITY_UPDATE;

    static final String GROUP_UPDATE = COMMUNITY_UPDATE;
    static final String ORGANIZATION_UPDATE = COMMUNITY_UPDATE;

    /**
     * The ordered game lock ({@code findWithLockByIdInOrderByIdAsc}: {@code ... order by g1_0.id for no key update}).
     * The single-row finder renders {@code id=$1 for no key update}, which this never matches.
     */
    static final String GAMES_IN_ID_ORDER_LOCK = "id for no key update";

    /** A game insert, whose FK check on its season takes {@code for key share}. */
    static final String GAME_INSERT = "insert into game (";

    static final String GROUP_ROW_LOCK = "select id from community where id = ? for no key update";

    static final String DONE = "done";

    static final long WAITER_SECONDS = 10;

    static final long NO_WAIT_SECONDS = 8;

    private ArchiveRaceSupport() {}

    static String waiterBehind(
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbcTemplate,
            String label,
            Runnable holderStep,
            String waitSite,
            Callable<String> waiter)
            throws Exception {
        return waiterBehindThenProbe(transactionManager, jdbcTemplate, label, holderStep, waitSite, waiter, () -> {});
    }

    static String waiterBehindThenProbe(
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbcTemplate,
            String label,
            Runnable holderStep,
            String waitSite,
            Callable<String> waiter,
            Runnable probe)
            throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbcTemplate, label, holderStep)) {
            gate.hold();
            Future<String> answer = pool.submit(waiter);
            gate.awaitWaiterOn(waitSite);
            probe.run();
            gate.release();
            return answer.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
    }

    static void assertGameRowFree(
            PlatformTransactionManager transactionManager,
            GameRepository gameRepository,
            JdbcTemplate jdbcTemplate,
            Long gameId) {
        assertThatCode(() -> {
                    try (GameRowLockGate game =
                            new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, gameId)) {
                        game.hold();
                    }
                })
                .as("the waiter holds the game row while it waits")
                .doesNotThrowAnyException();
    }

    static void assertTeamInstanceRowFree(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long teamInstanceId) {
        assertThatCode(() -> {
                    try (GameRowLockGate teamInstance = GameRowLockGate.holding(
                            transactionManager,
                            jdbcTemplate,
                            "TeamInstance " + teamInstanceId,
                            () -> new RosterTestFixtures(jdbcTemplate).lockSide(teamInstanceId))) {
                        teamInstance.hold();
                    }
                })
                .as("the waiter holds the team instance row while it waits")
                .doesNotThrowAnyException();
    }

    static void assertSeriesRowFree(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long seriesId) {
        assertThatCode(() -> {
                    try (GameRowLockGate series = GameRowLockGate.holding(
                            transactionManager,
                            jdbcTemplate,
                            "GameSeries " + seriesId,
                            () -> jdbcTemplate.queryForObject(
                                    "select id from game_series where id = ? for update", Long.class, seriesId))) {
                        series.hold();
                    }
                })
                .as("the waiter holds the series row while it waits")
                .doesNotThrowAnyException();
    }

    static String withoutWaiting(Future<String> call, String what) throws Exception {
        try {
            return call.get(NO_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError(what + " did not finish within " + NO_WAIT_SECONDS + " s: it waited", e);
        }
    }

    static String typename(Caller caller, String call) {
        String field = call.strip().substring(0, call.strip().indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    static PlaygroundPrincipal principal(Caller caller) {
        return new PlaygroundPrincipal(
                caller.id(),
                caller.sub(),
                caller.sub() + "@test.example.com",
                "First",
                "Last",
                caller.sub(),
                Set.of(new SimpleGrantedAuthority(
                        SecurityConstants.ROLE_PREFIX + PlaygroundPrincipalJwtAuthenticationConverter.USER_AUTHORITY)),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    static String outcome(Runnable call) {
        try {
            call.run();
            return DONE;
        } catch (RuntimeException e) {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
            return cause instanceof SQLException sql
                    ? "SQLSTATE " + sql.getSQLState()
                    : cause.getClass().getSimpleName();
        }
    }

    record Caller(HttpGraphQlTester tester, Long id, String sub) {}
}
