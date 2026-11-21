package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThatCode;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.core.repository.GameRepository;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The harness the archive race tests share: a holder runs one real service call in a transaction the test keeps
 * open, a waiter goes through GraphQL, and {@link GameRowLockGate#awaitWaiterOn} proves the statement the waiter is
 * blocked on before the holder commits. A call expected to wait for lock_timeout needs a tester with
 * responseTimeout above 10 s: GraphQlTester's default is 5 s, and so is that of the WebTestClient under it, so both
 * are raised.
 *
 * <p>Every gated core game write takes its parent's share lock first, so a core write behind an archive blocks on
 * LEAGUE_SHARE_LOCK or GROUP_SHARE_LOCK, and an archive behind a core write blocks on LEAGUE_UPDATE or GROUP_UPDATE. A
 * two-party row cannot deadlock, because its holder runs to completion first; the cycle needs a third party (the group
 * three-party rows).
 */
final class ArchiveRaceSupport {

    // The owner-row statements a waiter must be blocked on (the three OwnerArchiveGate / lockArchivedForShare queries,
    // and the archive's versioned UPDATE flushed by saveAndFlush).
    static final String LEAGUE_SHARE_LOCK = "from league where id = $1 for share";
    static final String GROUP_SHARE_LOCK = "from casual_group where id = $1 for share";
    static final String ORGANIZATION_SHARE_LOCK = "from organization where id = $1 for share";
    static final String ORGANIZATION_UPDATE = "update organization set";
    static final String LEAGUE_UPDATE = "update league set";
    static final String GROUP_UPDATE = "update casual_group set";

    /**
     * The ordered game lock ({@code findWithLockByIdInOrderByIdAsc}: {@code ... order by g1_0.id for no key update}).
     * The single-row finder renders {@code id=$1 for no key update}, which this never matches.
     */
    static final String GAMES_IN_ID_ORDER_LOCK = "id for no key update";

    /** A game insert, whose FK check on its season takes {@code for key share}. */
    static final String GAME_INSERT = "insert into game (";

    /** A raw holder of the group row, in the mode of the archive's own update, for the three-party rows. */
    static final String GROUP_ROW_LOCK = "select id from casual_group where id = ? for no key update";

    /** How long a waiter may take once the holder has committed. */
    static final long WAITER_SECONDS = 10;

    /** A call that must not wait finishes inside this, which stays under {@code lock_timeout} (10 s). */
    static final long NO_WAIT_SECONDS = 8;

    private ArchiveRaceSupport() {}

    /**
     * Holds {@code holderStep}'s transaction open, starts {@code waiter}, proves it is blocked behind the holder on
     * a statement containing {@code waitSite}, then commits the holder (rethrowing if it cannot, e.g. on a
     * deadlock) and returns the waiter's answer.
     */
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

    /**
     * Like {@link #waiterBehind}, but runs {@code probe} once the waiter is proven blocked and before the holder
     * commits, to check what the blocked waiter does or does not hold.
     */
    static String waiterBehindThenProbe(
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbcTemplate,
            String label,
            Runnable holderStep,
            String waitSite,
            Callable<String> waiter,
            Runnable probe)
            throws Exception {
        // The gate closes first, so a failed test still commits the holder before the pool waits for the waiter.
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

    /**
     * The probe: takes the game row lock from a third transaction and commits it again. It fails if a blocked waiter
     * already holds the game: {@code hold()} then cannot lock within 5 s, and {@code close()} may time out too. Both
     * mean the same failure.
     */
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

    /**
     * The probe for a team instance: takes its row lock ({@code for update}) from a third transaction and commits it
     * again. It fails, as {@link #assertGameRowFree} does, if a blocked waiter already holds the team instance.
     */
    static void assertTeamInstanceRowFree(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long teamInstanceId) {
        assertThatCode(() -> {
                    try (GameRowLockGate teamInstance = GameRowLockGate.holding(
                            transactionManager,
                            jdbcTemplate,
                            "TeamInstance " + teamInstanceId,
                            () -> jdbcTemplate.queryForObject(
                                    "select id from team_instance where id = ? for update",
                                    Long.class,
                                    teamInstanceId))) {
                        teamInstance.hold();
                    }
                })
                .as("the waiter holds the team instance row while it waits")
                .doesNotThrowAnyException();
    }

    /**
     * The probe for a series: takes its row lock ({@code for update}) from a third transaction and commits it again. It
     * fails, as {@link #assertGameRowFree} does, if a blocked waiter already holds the series.
     */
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

    /** The call's answer, failing clearly when it does not finish in {@link #NO_WAIT_SECONDS}: it waited for a lock. */
    static String withoutWaiting(Future<String> call, String what) throws Exception {
        try {
            return call.get(NO_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError(what + " did not finish within " + NO_WAIT_SECONDS + " s: it waited", e);
        }
    }

    /** Runs {@code call}, e.g. {@code archiveLeague(leagueId: "1")}, as a mutation and returns its {@code __typename}. */
    static String typename(Caller caller, String call) {
        String field = call.strip().substring(0, call.strip().indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    /**
     * A fresh principal per service call, so no per-request role memo is shared between transactions. It carries the
     * authority the JWT converter grants every user, which core's Cerbos checks (the game read) need as a role.
     */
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

    record Caller(HttpGraphQlTester tester, Long id, String sub) {}
}
