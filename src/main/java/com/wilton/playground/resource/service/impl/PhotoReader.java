package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

final class PhotoReader {

    private static final int COPY_BYTES = 8 * 1024;

    private final MemorySegment bytes;
    private long position;

    PhotoReader(MemorySegment bytes) {
        this.bytes = bytes;
    }

    long remaining() {
        return bytes.byteSize() - position;
    }

    PhotoReader lookAhead() {
        return new PhotoReader(bytes.asSlice(position));
    }

    PhotoReader take(long length) {
        long start = position;
        skip(length);
        return new PhotoReader(bytes.asSlice(start, length));
    }

    void skip(long length) {
        if (length < 0 || length > remaining()) {
            throw new InputNotAcceptedException();
        }
        position += length;
    }

    PhotoReader rest() {
        return take(remaining());
    }

    int nextByte() {
        if (remaining() == 0) {
            throw new InputNotAcceptedException();
        }
        return Byte.toUnsignedInt(bytes.get(ValueLayout.JAVA_BYTE, position++));
    }

    long number(int length, ByteOrder order) {
        long value = 0;
        for (int i = 0; i < length; i++) {
            long next = nextByte();
            value = order == ByteOrder.BIG_ENDIAN ? value << 8 | next : value | next << 8 * i;
        }
        return value;
    }

    String text(int length) {
        return new String(take(length).bytes.toArray(ValueLayout.JAVA_BYTE), StandardCharsets.ISO_8859_1);
    }

    boolean startsWith(String text) {
        return remaining() >= text.length() && lookAhead().text(text.length()).equals(text);
    }

    void copyTo(OutputStream out) throws IOException {
        byte[] buffer = new byte[(int) Math.min(COPY_BYTES, remaining())];
        while (remaining() > 0) {
            int length = (int) Math.min(buffer.length, remaining());
            MemorySegment.copy(bytes, ValueLayout.JAVA_BYTE, position, buffer, 0, length);
            out.write(buffer, 0, length);
            position += length;
        }
    }
}
