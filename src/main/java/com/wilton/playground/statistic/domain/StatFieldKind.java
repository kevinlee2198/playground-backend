package com.wilton.playground.statistic.domain;

import java.math.BigDecimal;
import java.util.OptionalInt;

public enum StatFieldKind {
    COUNT(0, 999, 1),
    SIGNED_YARDS(-99, 999, 1),
    INNINGS(0, 999, 3),
    FLAG(0, 1, 1);

    private static final BigDecimal MOST_THIRDS_IN_A_FRACTION = BigDecimal.TWO;
    private static final BigDecimal FAR_OUT_OF_RANGE = BigDecimal.valueOf(100_000);

    private final int min;
    private final int max;
    private final int storedPerUnit;

    StatFieldKind(int min, int max, int storedPerUnit) {
        this.min = min;
        this.max = max;
        this.storedPerUnit = storedPerUnit;
    }

    public int min() {
        return min;
    }

    public int max() {
        return max;
    }

    public boolean accepts(long stored) {
        return stored >= min * storedPerUnit && stored <= max * storedPerUnit;
    }

    public OptionalInt toStored(Object entered) {
        return switch (this) {
            case COUNT, SIGNED_YARDS -> OptionalInt.of((Integer) entered);
            case FLAG -> OptionalInt.of((Boolean) entered ? 1 : 0);
            case INNINGS -> toThirds(BigDecimal.valueOf(((Number) entered).doubleValue()));
        };
    }

    private OptionalInt toThirds(BigDecimal innings) {
        BigDecimal[] wholeAndFraction = innings.divideAndRemainder(BigDecimal.ONE);
        BigDecimal thirds = wholeAndFraction[1].movePointRight(1).stripTrailingZeros();
        if (thirds.signum() < 0 || thirds.compareTo(MOST_THIRDS_IN_A_FRACTION) > 0 || thirds.scale() > 0) {
            return OptionalInt.empty();
        }
        int whole = wholeAndFraction[0]
                .min(FAR_OUT_OF_RANGE)
                .max(FAR_OUT_OF_RANGE.negate())
                .intValue();
        return OptionalInt.of(whole * storedPerUnit + thirds.intValue());
    }
}
