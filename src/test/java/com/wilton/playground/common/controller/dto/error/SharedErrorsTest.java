package com.wilton.playground.common.controller.dto.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.exception.InputViolationsException;
import com.wilton.playground.common.shared.ViolationCode;
import java.util.List;
import org.junit.jupiter.api.Test;

class SharedErrorsTest {

    private static final InputViolation VIOLATION =
            InputViolation.atMost(List.of("stats", "3", "set", "hits"), ViolationCode.HITS_EXCEED_AT_BATS, 4);

    @Test
    void messages_areFixed_andHoldNothingFromTheRequest() {
        assertThat(new NotFoundError(NotFoundSubject.GAME, List.of(42L)).message())
                .isEqualTo(new NotFoundError(NotFoundSubject.GAME, List.of()).message())
                .isEqualTo("Not found, or not visible to the caller.");
        assertThat(new InputViolationsError(List.of(VIOLATION)).message())
                .isEqualTo("The input breaks one or more rules. Nothing was saved.");
        assertThat(new NotAllowedError(NotAllowedReason.ROLE_REQUIRED).message())
                .isEqualTo("The caller may not do this.");
        assertThat(new ReadOnlyError(ReadOnlySubject.GAME).message())
                .isEqualTo("Read-only: the target, or something it belongs to, is archived or closed.");
    }

    @Test
    void theExceptionCarriesTheViolations_andNamesNoneInItsMessage() {
        InputViolationsException exception = new InputViolationsException(List.of(VIOLATION));

        assertThat(exception.getViolations()).containsExactly(VIOLATION);
        assertThat(exception).hasMessage("The input breaks one or more rules");
    }

    @Test
    void aViolationHoldsOnlyTheLimitThatApplies() {
        List<String> path = List.of("stats");

        assertThat(InputViolation.atLeast(path, ViolationCode.TOO_FEW, 1))
                .isEqualTo(new InputViolation(path, ViolationCode.TOO_FEW, 1.0, null, null, null));
        assertThat(InputViolation.atMost(path, ViolationCode.TOO_MANY, 200))
                .isEqualTo(new InputViolation(path, ViolationCode.TOO_MANY, null, 200.0, null, null));
        assertThat(InputViolation.between(path, ViolationCode.OUT_OF_RANGE, 0, 999))
                .isEqualTo(new InputViolation(path, ViolationCode.OUT_OF_RANGE, 0.0, 999.0, null, null));
        assertThat(new InputViolation(path, ViolationCode.DUPLICATE))
                .isEqualTo(new InputViolation(path, ViolationCode.DUPLICATE, null, null, null, null));
    }
}
