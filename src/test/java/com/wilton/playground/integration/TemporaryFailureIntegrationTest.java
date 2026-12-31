package com.wilton.playground.integration;

import static com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.startedGame;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.Account;
import com.wilton.playground.integration.errors.ProbeConfiguration;
import com.wilton.playground.integration.errors.ProbeTransaction;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import jakarta.persistence.EntityManager;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class TemporaryFailureIntegrationTest extends AbstractErrorIntegrationTest {

    enum Access {
        REPOSITORY,
        ENTITY_MANAGER
    }

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private TennisStatsRepository tennisStatsRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private ProbeTransaction probeTransaction;

    private TransactionTemplate tx;
    private TransactionTemplate elsewhere;
    private HttpGraphQlTester owner;
    private Long gameId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        elsewhere = new TransactionTemplate(transactionManager);
        elsewhere.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        owner = authenticatedTester("temporary-failure-owner");
        gameId = Long.valueOf(createTennisSinglesGameAndGetId(owner));
    }

    @ParameterizedTest
    @EnumSource
    void aLockWaitThatRunsOut_isUnavailable(Access access) throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertUnavailable(() -> tx.executeWithoutResult(_ -> {
                jdbc.execute("set local lock_timeout = '200ms'");
                lockGame(access, gameId);
            }));
        }
    }

    @ParameterizedTest
    @EnumSource
    void aDeadlock_isUnavailable(Access access) throws Exception {
        Long otherGameId = Long.valueOf(createTennisSinglesGameAndGetId(owner));
        CountDownLatch bothHoldOne = new CountDownLatch(2);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> winner = executor.submit(() -> tx.executeWithoutResult(_ -> {
                jdbc.execute("set local deadlock_timeout = '9s'");
                lockGame(Access.REPOSITORY, otherGameId);
                meet(bothHoldOne);
                lockGame(Access.REPOSITORY, gameId);
            }));

            assertUnavailable(() -> tx.executeWithoutResult(_ -> {
                lockGame(Access.REPOSITORY, gameId);
                meet(bothHoldOne);
                lockGame(access, otherGameId);
            }));
            winner.get(10, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest
    @EnumSource
    void aSerializationFailure_isUnavailable(Access access) {
        TransactionTemplate serializable = new TransactionTemplate(transactionManager);
        serializable.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);

        assertUnavailable(() -> serializable.executeWithoutResult(_ -> {
            jdbc.queryForObject("select description from game where id = ?", String.class, gameId);
            elsewhere.executeWithoutResult(
                    _ -> jdbc.update("update game set description = 'other' where id = ?", gameId));
            lockGame(access, gameId);
        }));
    }

    @ParameterizedTest
    @EnumSource
    void aLostOptimisticLock_whereTheCallerSentNoVersion_isUnavailable(Access access) {
        Account player = new Account(owner, getCurrentUserId(owner));
        String startedGameId = startedGame(player, "tennis", "format: SINGLES", player);
        Long statsId = StatsTestClient.save(
                        owner,
                        StatsMutation.TENNIS,
                        startedGameId,
                        "id",
                        StatsTestClient.row(rosters.placeOf(startedGameId, player.id()), "aces: 2"))
                .path("saveTennisStats.stats[0].id")
                .entity(Long.class)
                .get();

        assertUnavailable(() -> tx.executeWithoutResult(_ -> {
            TennisStats stats = tennisStatsRepository.findById(statsId).orElseThrow();
            elsewhere.executeWithoutResult(
                    _ -> jdbc.update("update tennis_stats set version = version + 1 where id = ?", statsId));
            stats.setAces(3);
            switch (access) {
                case REPOSITORY -> tennisStatsRepository.flush();
                case ENTITY_MANAGER -> entityManager.flush();
            }
        }));
    }

    @ParameterizedTest
    @EnumSource
    void aConnectionLostBeforeTheCommit_isUnavailable(Access access) {
        assertUnavailable(() -> tx.executeWithoutResult(_ -> {
            lockGame(access, gameId);
            loseTheConnection();
        }));
    }

    @ParameterizedTest
    @EnumSource
    void aConnectionLostMidway_isUnavailable(Access access) {
        assertUnavailable(() -> tx.executeWithoutResult(_ -> {
            loseTheConnection();
            lockGame(access, gameId);
        }));
    }

    @Test
    void aFailureWhoseRollbackFailsToo_isLoggedOnce_asAWarning_withoutItsText(CapturedOutput output) {
        assertUnavailable(() -> probeTransaction.run(this::failOnALostConnection));

        assertLoggedOnceAsAWarningWithoutItsText(output);
    }

    @Test
    void aFailureInATransactionTemplate_whoseRollbackFailsToo_isLoggedOnce_asAWarning_withoutItsText(
            CapturedOutput output) {
        assertUnavailable(() -> tx.executeWithoutResult(_ -> failOnALostConnection()));

        assertLoggedOnceAsAWarningWithoutItsText(output);
    }

    private void failOnALostConnection() {
        loseTheConnection();
        throw new IllegalStateException(ProbeConfiguration.MARKER);
    }

    private static void assertLoggedOnceAsAWarningWithoutItsText(CapturedOutput output) {
        String log = output.getAll();
        assertThat(log.contains(ProbeConfiguration.MARKER))
                .as("the text of the first failure is in the log")
                .isFalse();
        assertThat(log.lines().filter(line -> line.contains("Failure at Query.probeStep, reference ")))
                .singleElement()
                .asString()
                .contains(" WARN ");
        assertThat(log.contains("\norg.springframework.dao.DataAccessResourceFailureException\n\tat "))
                .as("the failed rollback is logged by class and frames")
                .isTrue();
    }

    @Test
    void storageThatDoesNotAnswerWhileAnUploadIsConfirmed_isUnavailable() {
        UploadTestFixtures fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbc);
        fixtures.stubPresign();
        String resourceId = fixtures.requestUpload(owner, "userProfilePicture: { placeholder: false }", "image/png");
        doThrow(ApiCallTimeoutException.create(2000)).when(s3Client).headObject(any(HeadObjectRequest.class));

        owner.document("mutation { confirmUpload(input: { resourceId: %s }) { __typename } }".formatted(resourceId))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                    assertThat(error.getErrorType()).hasToString("UNAVAILABLE");
                    assertThat(error.getMessage()).isEqualTo("Temporarily unavailable");
                }));
    }

    private void loseTheConnection() {
        Integer pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
        elsewhere.executeWithoutResult(
                _ -> jdbc.queryForObject("select pg_terminate_backend(?, 5000)", Boolean.class, pid));
    }

    private void lockGame(Access access, Long id) {
        switch (access) {
            case REPOSITORY -> gameRepository.findWithLockById(id);
            case ENTITY_MANAGER ->
                entityManager
                        .createNativeQuery("select id from game where id = :id for no key update")
                        .setParameter("id", id)
                        .getSingleResult();
        }
    }

    private static void meet(CountDownLatch latch) {
        latch.countDown();
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
