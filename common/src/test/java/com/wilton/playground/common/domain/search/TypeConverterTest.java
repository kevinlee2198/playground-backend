package com.wilton.playground.common.domain.search;

import com.wilton.playground.common.game.SportType;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

public class TypeConverterTest {
    @Test
    public void testConvertLong() {
        Long expected = 1L;
        Long result;

        result = TypeConverter.convertToLong(expected);
        assertEquals(expected, result);

        result = TypeConverter.convertToLong("1");
        assertEquals(expected, result);
    }

    @Test
    public void testConvertInteger() {
        Integer expected = 1;
        Integer result;

        result = TypeConverter.convertToInteger(expected);
        assertEquals(expected, result);

        result = TypeConverter.convertToInteger("1");
        assertEquals(expected, result);
    }

    @Test
    public void testConvertInstant() {
        Instant expected = Instant.now();
        Instant result;

        result = TypeConverter.convertToInstant(expected);
        assertEquals(expected, result);

        result = TypeConverter.convertToInstant(String.valueOf(expected));
        assertEquals(expected, result);
    }

    @Test
    public void testConvertEnum() {
        SportType expected = SportType.BASKETBALL;
        SportType result;

        result = TypeConverter.convertToEnum(SportType.BASKETBALL, SportType.class);
        assertEquals(expected, result);

        result = TypeConverter.convertToEnum(SportType.BASEBALL, SportType.class);
        assertNotEquals(expected, result);

        result = TypeConverter.convertToEnum("BASKETBALL", SportType.class);
        assertEquals(expected, result);
    }
}
