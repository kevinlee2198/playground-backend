package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;

final class GifCleaner {

    private static final Set<String> VERSIONS = Set.of("GIF87a", "GIF89a");
    private static final int SCREEN_BYTES = 7;
    private static final int SCREEN_FLAGS = 4;
    private static final int IMAGE_BYTES = 9;
    private static final int IMAGE_FLAGS = 8;

    private static final int IMAGE = 0x2C;
    private static final int EXTENSION = 0x21;
    private static final int TRAILER = 0x3B;
    private static final int GRAPHIC_CONTROL = 0xF9;
    private static final int APPLICATION = 0xFF;

    private static final Set<String> LOOPS = Set.of("NETSCAPE2.0", "ANIMEXTS1.0");
    private static final int LOOP_BYTES = 3;
    private static final int LOOP_COUNT = 1;

    private GifCleaner() {}

    static void clean(PhotoReader in, OutputStream out) throws IOException {
        PhotoReader version = in.take(6);
        if (!VERSIONS.contains(version.lookAhead().text(6))) {
            throw new InputNotAcceptedException();
        }
        version.copyTo(out);
        copyWithColours(SCREEN_BYTES, SCREEN_FLAGS, in, out);

        boolean sawPicture = false;
        int block = in.nextByte();
        while (block == IMAGE || block == EXTENSION) {
            if (block == IMAGE) {
                sawPicture = true;
                out.write(IMAGE);
                copyWithColours(IMAGE_BYTES, IMAGE_FLAGS, in, out);
                out.write(in.nextByte());
                copyParts(in, out);
            } else {
                cleanExtension(in, out);
            }
            block = in.remaining() == 0 ? TRAILER : in.nextByte();
        }
        if (!sawPicture) {
            throw new InputNotAcceptedException();
        }
        out.write(TRAILER);
    }

    private static void cleanExtension(PhotoReader in, OutputStream out) throws IOException {
        int label = in.nextByte();
        if (label == GRAPHIC_CONTROL) {
            out.write(EXTENSION);
            out.write(GRAPHIC_CONTROL);
            copyParts(in, out);
            return;
        }
        PhotoReader name = nextPart(in);
        if (name.remaining() == 0) {
            return;
        }
        boolean loops = label == APPLICATION && LOOPS.contains(name.lookAhead().text((int) name.remaining()));
        for (PhotoReader part = nextPart(in); part.remaining() > 0; part = nextPart(in)) {
            if (loops && part.remaining() == LOOP_BYTES && part.lookAhead().nextByte() == LOOP_COUNT) {
                loops = false;
                out.write(EXTENSION);
                out.write(APPLICATION);
                writePart(name, out);
                writePart(part, out);
                out.write(0);
            }
        }
    }

    private static void copyWithColours(int length, int flagsAt, PhotoReader in, OutputStream out) throws IOException {
        PhotoReader description = in.take(length);
        PhotoReader flagsFirst = description.lookAhead();
        flagsFirst.skip(flagsAt);
        int flags = flagsFirst.nextByte();
        description.copyTo(out);
        boolean hasColours = (flags & 0x80) != 0;
        if (hasColours) {
            in.take(3L << (flags & 0x07) + 1).copyTo(out);
        }
    }

    private static void copyParts(PhotoReader in, OutputStream out) throws IOException {
        PhotoReader parts = in.lookAhead();
        int length;
        do {
            length = in.nextByte();
            in.skip(length);
        } while (length > 0);
        parts.take(parts.remaining() - in.remaining()).copyTo(out);
    }

    private static PhotoReader nextPart(PhotoReader in) {
        return in.take(in.nextByte());
    }

    private static void writePart(PhotoReader part, OutputStream out) throws IOException {
        out.write((int) part.remaining());
        part.copyTo(out);
    }
}
