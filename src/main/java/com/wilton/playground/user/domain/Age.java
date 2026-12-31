package com.wilton.playground.user.domain;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;

public final class Age {

    private static final int OLD_ENOUGH_FOR_AN_ACCOUNT = 18;
    private static final int OLDEST = 120;

    private Age() {}

    /** Null when {@code birthDate} is null. */
    public static Integer inYears(LocalDate birthDate) {
        return inYears(birthDate, LocalDate.now(ZoneOffset.UTC));
    }

    static Integer inYears(LocalDate birthDate, LocalDate today) {
        return birthDate == null ? null : Period.between(birthDate, today).getYears();
    }

    public static boolean canBeTheBirthDateOfSomebody(LocalDate birthDate, LocalDate today) {
        return !birthDate.isAfter(today) && !birthDate.isBefore(today.minusYears(OLDEST));
    }

    public static boolean isOldEnoughForAnAccount(LocalDate birthDate, LocalDate today) {
        return inYears(birthDate, today) >= OLD_ENOUGH_FOR_AN_ACCOUNT;
    }
}
