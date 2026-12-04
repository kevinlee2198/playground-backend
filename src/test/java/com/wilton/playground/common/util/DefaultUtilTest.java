package com.wilton.playground.common.util;

import static com.wilton.playground.common.util.DefaultUtil.defaultIntLessThan;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DefaultUtilTest {

    @Test
    void testDefaultIntLessThan() {
        Integer defaultValue = 10;

        assertEquals(defaultValue, defaultIntLessThan(null, defaultValue));
        assertEquals(defaultValue, defaultIntLessThan(100, defaultValue));
        assertEquals(5, defaultIntLessThan(5, defaultValue));
    }
}
