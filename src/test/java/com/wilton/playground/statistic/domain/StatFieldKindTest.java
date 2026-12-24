package com.wilton.playground.statistic.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class StatFieldKindTest {

    @ParameterizedTest
    @CsvSource({"0, 0", "0.1, 1", "0.2, 2", "1, 3", "6.0, 18", "6.1, 19", "6.2, 20", "999, 2997", "1000, 3000"})
    void innings_areStoredInThirds(double entered, int thirds) {
        assertThat(StatFieldKind.INNINGS.toStored(entered)).isEqualTo(OptionalInt.of(thirds));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.3, 5.5, 6.25, 6.11, 6.9, -0.1, -1.2})
    void innings_thatEndInAnythingElse_haveNoStoredForm(double entered) {
        assertThat(StatFieldKind.INNINGS.toStored(entered)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(doubles = {1e300, -1e300, 4_000_000_000.0})
    void inningsFarOutOfRange_stayOutOfRange(double entered) {
        assertThat(StatFieldKind.INNINGS.accepts(
                        StatFieldKind.INNINGS.toStored(entered).orElseThrow()))
                .isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "COUNT, 0, true",
        "COUNT, 999, true",
        "COUNT, -1, false",
        "COUNT, 1000, false",
        "SIGNED_YARDS, -99, true",
        "SIGNED_YARDS, -100, false",
        "SIGNED_YARDS, 999, true",
        "SIGNED_YARDS, 1000, false",
        "INNINGS, 0, true",
        "INNINGS, 2997, true",
        "INNINGS, 2998, false",
        "INNINGS, -1, false"
    })
    void acceptsWhatIsWithinTheLimits(StatFieldKind kind, int stored, boolean accepted) {
        assertThat(kind.accepts(stored)).isEqualTo(accepted);
    }

    @Test
    void flags_areStoredAsZeroOrOne() {
        assertThat(StatFieldKind.FLAG.toStored(true)).isEqualTo(OptionalInt.of(1));
        assertThat(StatFieldKind.FLAG.toStored(false)).isEqualTo(OptionalInt.of(0));
    }
}
