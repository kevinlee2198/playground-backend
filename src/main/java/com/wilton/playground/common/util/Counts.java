package com.wilton.playground.common.util;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;

public final class Counts {

    private Counts() {}

    public static void requireOneTo(int most, int count) {
        if (count == 0) {
            throw new InputNotAcceptedException();
        }
        if (count > most) {
            throw new SizeException();
        }
    }
}
