package com.wilton.playground.user.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AgeTest {

    @ParameterizedTest
    @CsvSource({
        "2008-06-16, 2026-06-15, 17, false",
        "2008-06-15, 2026-06-15, 18, true",
        "2008-02-29, 2026-02-28, 17, false",
        "2008-02-29, 2026-03-01, 18, true"
    })
    void anAccountIsAllowed_fromThe18thBirthdayOn(LocalDate birthDate, LocalDate today, int years, boolean allowed) {
        assertThat(Age.inYears(birthDate, today)).isEqualTo(years);
        assertThat(Age.isOldEnoughForAnAccount(birthDate, today)).isEqualTo(allowed);
    }

    @ParameterizedTest
    @CsvSource({"2026-06-16, false", "2026-06-15, true", "1906-06-15, true", "1906-06-14, false"})
    void aBirthDate_isNotInTheFuture_norMoreThan120YearsAgo(LocalDate birthDate, boolean possible) {
        assertThat(Age.canBeTheBirthDateOfSomebody(birthDate, LocalDate.of(2026, 6, 15)))
                .isEqualTo(possible);
    }
}
