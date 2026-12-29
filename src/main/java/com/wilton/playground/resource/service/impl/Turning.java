package com.wilton.playground.resource.service.impl;

import static java.nio.ByteOrder.BIG_ENDIAN;
import static java.nio.ByteOrder.LITTLE_ENDIAN;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class Turning {

    static final int NONE = 1;

    private static final int LAST = 8;
    private static final int ORIENTATION_TAG = 0x0112;
    private static final int SHORT_TYPE = 3;
    private static final int BLOCK_BYTES = 26;

    private Turning() {}

    static int of(PhotoReader exif) {
        try {
            return read(exif);
        } catch (InputNotAcceptedException _) {
            return NONE;
        }
    }

    private static int read(PhotoReader exif) {
        PhotoReader directory = exif.lookAhead();
        ByteOrder order;
        switch (exif.text(4)) {
            case "MM\0*" -> order = BIG_ENDIAN;
            case "II*\0" -> order = LITTLE_ENDIAN;
            default -> {
                return NONE;
            }
        }
        directory.skip(exif.number(4, order));
        long entries = directory.number(2, order);
        for (long i = 0; i < entries; i++) {
            long tag = directory.number(2, order);
            long type = directory.number(2, order);
            long count = directory.number(4, order);
            PhotoReader value = directory.take(4);
            if (tag == ORIENTATION_TAG) {
                int turning = (int) value.number(2, order);
                return type == SHORT_TYPE && count == 1 && turning > NONE && turning <= LAST ? turning : NONE;
            }
        }
        return NONE;
    }

    static byte[] block(int turning) {
        return ByteBuffer.allocate(BLOCK_BYTES)
                .putInt(0x4D4D002A)
                .putInt(8)
                .putShort((short) 1)
                .putShort((short) ORIENTATION_TAG)
                .putShort((short) SHORT_TYPE)
                .putInt(1)
                .putShort((short) turning)
                .array();
    }
}
