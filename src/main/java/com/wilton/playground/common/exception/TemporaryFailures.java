package com.wilton.playground.common.exception;

import dev.cerbos.sdk.CerbosException;
import jakarta.persistence.OptimisticLockException;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.hibernate.StaleStateException;
import org.hibernate.TransactionException;
import org.springframework.dao.OptimisticLockingFailureException;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.RetryableException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** The one list of failures after which the same request can succeed later. */
public final class TemporaryFailures {

    private static final Set<String> SERIALIZATION_OR_LOCK = Set.of("40001", "40P01", "55P03");
    private static final Set<String> DATABASE_NOT_AVAILABLE = Set.of("53300", "57P01", "57P02", "57P03");
    private static final Set<String> CONNECTION_FAILED = Set.of("08000", "08001", "08003", "08006", "08007");

    private static final int DEADLINE_EXCEEDED = 4;
    private static final int UNAVAILABLE = 14;

    private static final int TOO_MANY_REQUESTS = 429;
    private static final int INTERNAL_SERVER_ERROR = 500;

    private TemporaryFailures() {}

    /**
     * Whether {@code failure}, or anything that caused it, is on the list. If the database gave a state, the state
     * alone decides, because the pool reports a refused password with the same type as a pool that ran empty. A commit
     * or rollback that fails without a state counts too: its connection was already lost.
     */
    public static boolean isTemporary(Throwable failure) {
        Set<Throwable> chain = chainOf(failure);
        List<String> states = chain.stream()
                .filter(SQLException.class::isInstance)
                .map(SQLException.class::cast)
                .map(SQLException::getSQLState)
                .filter(Objects::nonNull)
                .toList();
        return states.isEmpty()
                ? chain.stream().anyMatch(TemporaryFailures::isTemporaryByType)
                : states.stream().anyMatch(TemporaryFailures::isTemporaryState);
    }

    private static boolean isTemporaryState(String state) {
        return SERIALIZATION_OR_LOCK.contains(state)
                || DATABASE_NOT_AVAILABLE.contains(state)
                || CONNECTION_FAILED.contains(state);
    }

    private static boolean isTemporaryByType(Throwable failure) {
        return switch (failure) {
            case SQLTransientConnectionException _,
                    OptimisticLockingFailureException _,
                    OptimisticLockException _,
                    StaleStateException _,
                    ApiCallTimeoutException _,
                    ApiCallAttemptTimeoutException _,
                    RetryableException _ -> true;
            case TransactionException unfinished -> unfinished.getCause() instanceof SQLException;
            case CerbosException refused ->
                refused.getStatusCode() == DEADLINE_EXCEEDED || refused.getStatusCode() == UNAVAILABLE;
            case S3Exception refused ->
                refused.statusCode() == TOO_MANY_REQUESTS
                        || refused.statusCode() >= INTERNAL_SERVER_ERROR
                        || refused.isThrottlingException();
            case SdkClientException unanswered -> chainOf(unanswered).stream().anyMatch(IOException.class::isInstance);
            default -> false;
        };
    }

    private static Set<Throwable> chainOf(Throwable failure) {
        Set<Throwable> chain = new LinkedHashSet<>();
        Throwable current = failure;
        while (current != null && chain.add(current)) {
            current = current.getCause();
        }
        return chain;
    }
}
