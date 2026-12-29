package com.wilton.playground.common.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.cerbos.sdk.CerbosException;
import java.sql.SQLException;
import java.util.stream.Stream;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;
import software.amazon.awssdk.services.s3.model.S3Exception;

@ExtendWith(OutputCaptureExtension.class)
class FailureLogTest {

    private static final Logger log = LoggerFactory.getLogger(FailureLogTest.class);
    private static final String MARKER = "leaked-marker";

    @Test
    void write_namesPlaceReferenceClassesAndFrames_butNoMessage(CapturedOutput output) {
        FailureLog.write(
                log,
                Level.ERROR,
                "Mutation.updateGame",
                "the-reference",
                new IllegalStateException(MARKER, new IllegalArgumentException(MARKER)));

        assertThat(output.getAll())
                .contains("Mutation.updateGame", "the-reference")
                .contains("java.lang.IllegalStateException", "Caused by: java.lang.IllegalArgumentException")
                .contains("\tat " + FailureLogTest.class.getName())
                .doesNotContain(MARKER);
    }

    private static Stream<Arguments> failuresWithACode() {
        CerbosException refusedByCerbos = mock(CerbosException.class);
        when(refusedByCerbos.getStatusCode()).thenReturn(3);
        when(refusedByCerbos.getStackTrace()).thenReturn(new StackTraceElement[0]);
        SQLException duplicate = new SQLException(MARKER, "23505");
        return Stream.of(
                Arguments.of(new SQLException(MARKER, "28P01"), "java.sql.SQLException (SQL state 28P01)\n"),
                Arguments.of(new SQLException(MARKER), "java.sql.SQLException\n"),
                Arguments.of(
                        new ConstraintViolationException(MARKER, duplicate, "playground_user_username_uq"),
                        "org.hibernate.exception.ConstraintViolationException (constraint playground_user_username_uq)\n"),
                Arguments.of(
                        new ConstraintViolationException(MARKER, duplicate, null),
                        "org.hibernate.exception.ConstraintViolationException\n"),
                Arguments.of(refusedByCerbos, "dev.cerbos.sdk.CerbosException (status 3)\n"),
                Arguments.of(
                        S3Exception.builder().statusCode(403).message(MARKER).build(),
                        "software.amazon.awssdk.services.s3.model.S3Exception (status 403)\n"),
                Arguments.of(
                        new RestClientResponseException(MARKER, HttpStatus.BAD_GATEWAY, MARKER, null, null, null),
                        "org.springframework.web.client.RestClientResponseException (status 502)\n"));
    }

    @ParameterizedTest
    @MethodSource("failuresWithACode")
    void write_addsTheCodeThatTellsFailuresOfOneClassApart(Exception failure, String entry, CapturedOutput output) {
        FailureLog.write(log, Level.ERROR, "Query.game", "the-reference", new IllegalStateException(MARKER, failure));

        assertThat(output.getAll()).contains("\nCaused by: " + entry).doesNotContain(MARKER);
    }

    @Test
    void write_ofAFailureThatCannotBeRead_stillNamesPlaceReferenceAndClass(CapturedOutput output) {
        class UnreadableException extends RuntimeException {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException(MARKER);
            }
        }

        FailureLog.write(log, Level.ERROR, "Query.game", "the-reference", new UnreadableException());

        assertThat(output.getAll())
                .contains("Failure at Query.game, reference the-reference\n" + UnreadableException.class.getName())
                .doesNotContain(MARKER);
    }

    @Test
    void write_stopsAtACauseItHasAlreadyWritten(CapturedOutput output) {
        IllegalStateException first = new IllegalStateException();
        first.initCause(new IllegalArgumentException(first));

        FailureLog.write(log, Level.ERROR, "Query.game", "the-reference", first);

        assertThat(output.getAll()).containsOnlyOnce("java.lang.IllegalStateException");
    }
}
