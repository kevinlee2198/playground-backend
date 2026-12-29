package com.wilton.playground.common.logging;

import dev.cerbos.sdk.CerbosException;
import graphql.schema.DataFetchingEnvironment;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.event.Level;
import org.springframework.web.client.RestClientResponseException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Writes a failure to the log without any text that could hold a person's data. */
public final class FailureLog {

    private FailureLog() {}

    /**
     * Writes the class names, codes and stack frames of {@code failure} and its causes, never their messages.
     *
     * @param place the schema field or step that failed, never text from a caller
     * @param reference the id the caller was given for this request
     */
    public static void write(Logger log, Level level, String place, String reference, Throwable failure) {
        log.atLevel(level).log("Failure at {}, reference {}{}", place, reference, traceOf(failure));
    }

    /** The schema's own name of the field, such as {@code Mutation.updateGame}, not the caller's alias. */
    public static String place(DataFetchingEnvironment env) {
        return env.getExecutionStepInfo().getObjectType().getName() + "."
                + env.getField().getName();
    }

    /**
     * The class names, codes and stack frames of {@code failure} and its causes, never their messages. Starts on a new
     * line, so it goes at the end of a log line. For work that has no request, such as a job.
     */
    public static String traceOf(Throwable failure) {
        try {
            return fullTraceOf(failure);
        } catch (RuntimeException _) {
            return "\n" + failure.getClass().getName();
        }
    }

    private static String fullTraceOf(Throwable failure) {
        StringBuilder trace = new StringBuilder();
        Set<Throwable> written = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && written.add(current); current = current.getCause()) {
            trace.append(current == failure ? "\n" : "\nCaused by: ")
                    .append(current.getClass().getName())
                    .append(codeOf(current));
            for (StackTraceElement frame : current.getStackTrace()) {
                trace.append("\n\tat ").append(frame);
            }
        }
        return trace.toString();
    }

    private static String codeOf(Throwable failure) {
        return switch (failure) {
            case SQLException sql when sql.getSQLState() != null -> " (SQL state " + sql.getSQLState() + ")";
            case ConstraintViolationException broken
            when broken.getConstraintName() != null -> " (constraint " + broken.getConstraintName() + ")";
            case CerbosException refused -> " (status " + refused.getStatusCode() + ")";
            case S3Exception refused -> " (status " + refused.statusCode() + ")";
            case RestClientResponseException refused ->
                " (status " + refused.getStatusCode().value() + ")";
            default -> "";
        };
    }
}
