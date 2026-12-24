package com.wilton.playground.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.cerbos.sdk.CerbosException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import java.util.stream.Stream;
import org.hibernate.StaleObjectStateException;
import org.hibernate.StaleStateException;
import org.hibernate.TransactionException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.RetryableException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

class TemporaryFailuresTest {

    private static Stream<RuntimeException> wrapped(SQLException cause) {
        GenericJDBCException hibernate = new GenericJDBCException("statement", cause);
        return Stream.of(
                hibernate,
                new JpaSystemException(hibernate),
                new CannotCreateTransactionException("begin", cause),
                new PersistenceException("query", cause));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "40001", "40P01", "55P03", "53300", "57P01", "57P02", "57P03", "08000", "08001", "08003", "08006",
                "08007"
            })
    void aListedState_isTemporary_insideEveryWrapper(String state) {
        assertThat(wrapped(new SQLException("driver", state))).allMatch(TemporaryFailures::isTemporary);
    }

    @ParameterizedTest
    @ValueSource(strings = {"08004", "08P01", "57014", "23505", "28P01", "42601"})
    void anyOtherState_isNotTemporary_whateverTheWrapper(String state) {
        SQLException cause = new SQLException("driver", state);

        assertThat(wrapped(cause)).noneMatch(TemporaryFailures::isTemporary);
        assertThat(TemporaryFailures.isTemporary(new PessimisticLockingFailureException("lock", cause)))
                .isFalse();
        assertThat(TemporaryFailures.isTemporary(new OptimisticLockException("version", cause)))
                .isFalse();
    }

    @Test
    void aListedStateDeeperInTheChain_isTemporary() {
        SQLException outer = new SQLException("pool", "99999", new SQLException("driver", "08006"));

        assertThat(wrapped(outer)).allMatch(TemporaryFailures::isTemporary);
    }

    @Test
    void anEmptyPool_isTemporary_unlessTheLastAttemptHadAnotherReason() {
        assertThat(wrapped(new SQLTransientConnectionException("pool"))).allMatch(TemporaryFailures::isTemporary);
        assertThat(wrapped(new SQLTransientConnectionException("pool", "08001")))
                .allMatch(TemporaryFailures::isTemporary);
        assertThat(wrapped(new SQLTransientConnectionException("pool", "28P01")))
                .noneMatch(TemporaryFailures::isTemporary);
    }

    @Test
    void aRollbackOrCommitOnALostConnection_isTemporary() {
        assertThat(endingFailedWith(new SQLException("closed"))).allMatch(TemporaryFailures::isTemporary);
        assertThat(endingFailedWith(new SQLException("driver", "08006"))).allMatch(TemporaryFailures::isTemporary);
    }

    @Test
    void aRollbackOrCommitThatFailsForAnotherReason_isNotTemporary() {
        assertThat(endingFailedWith(new IllegalStateException())).noneMatch(TemporaryFailures::isTemporary);
        assertThat(endingFailedWith(new SQLException("driver", "23505"))).noneMatch(TemporaryFailures::isTemporary);
        assertThat(endingFailedWith(new IllegalStateException(new SQLException("closed"))))
                .noneMatch(TemporaryFailures::isTemporary);
        assertThat(wrapped(new SQLException("closed"))).noneMatch(TemporaryFailures::isTemporary);
    }

    private static Stream<RuntimeException> endingFailedWith(Exception cause) {
        TransactionException hibernate = new TransactionException("end", cause);
        return Stream.of(hibernate, new JpaSystemException(hibernate));
    }

    private static List<RuntimeException> lostOptimisticLocks() {
        return List.of(
                new ObjectOptimisticLockingFailureException("League", 1L),
                new OptimisticLockException(),
                new StaleStateException("row"),
                new PersistenceException(new StaleObjectStateException("League", 1L)));
    }

    @ParameterizedTest
    @MethodSource("lostOptimisticLocks")
    void aLostOptimisticLock_isTemporary(RuntimeException failure) {
        assertThat(TemporaryFailures.isTemporary(failure)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 14})
    void anAuthorisationServiceThatDoesNotAnswer_isTemporary(int code) {
        assertThat(TemporaryFailures.isTemporary(cerbos(code))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 7, 13})
    void aRequestTheAuthorisationServiceRefuses_isNotTemporary(int code) {
        assertThat(TemporaryFailures.isTemporary(cerbos(code))).isFalse();
    }

    private static List<RuntimeException> temporaryStorageFailures() {
        return List.of(
                ApiCallTimeoutException.create(2000),
                ApiCallAttemptTimeoutException.create(1000),
                RetryableException.create("again"),
                SdkClientException.create("read", new IllegalStateException(new SocketTimeoutException())),
                s3(429),
                s3(500),
                s3(503),
                S3Exception.builder()
                        .statusCode(400)
                        .awsErrorDetails(AwsErrorDetails.builder()
                                .errorCode("RequestThrottled")
                                .build())
                        .build());
    }

    @ParameterizedTest
    @MethodSource("temporaryStorageFailures")
    void storageThatIsSlowUnreachableOrOverloaded_isTemporary(RuntimeException failure) {
        assertThat(TemporaryFailures.isTemporary(failure)).isTrue();
    }

    private static List<Exception> failuresThatWillRepeat() {
        return List.of(
                SdkClientException.create("no credentials"),
                s3(403),
                s3(404),
                new IllegalStateException(),
                new IOException(),
                new DataIntegrityViolationException("constraint"),
                new CannotCreateTransactionException("begin"));
    }

    @ParameterizedTest
    @MethodSource("failuresThatWillRepeat")
    void anythingElse_isNotTemporary(Exception failure) {
        assertThat(TemporaryFailures.isTemporary(failure)).isFalse();
    }

    @Test
    void aChainThatEndsInItself_isWalkedOnce() {
        IllegalStateException first = new IllegalStateException();
        first.initCause(new IllegalArgumentException(first));

        assertThat(TemporaryFailures.isTemporary(first)).isFalse();
    }

    private static CerbosException cerbos(int code) {
        CerbosException failure = mock(CerbosException.class);
        when(failure.getStatusCode()).thenReturn(code);
        return failure;
    }

    private static RuntimeException s3(int status) {
        return S3Exception.builder().statusCode(status).build();
    }
}
