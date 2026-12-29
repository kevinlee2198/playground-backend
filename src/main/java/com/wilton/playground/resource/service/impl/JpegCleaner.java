package com.wilton.playground.resource.service.impl;

import static java.nio.ByteOrder.BIG_ENDIAN;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;

final class JpegCleaner {

    private static final int START_OF_IMAGE = 0xD8;
    private static final int END_OF_IMAGE = 0xD9;
    private static final int START_OF_SCAN = 0xDA;
    private static final int FIRST_RESTART = 0xD0;
    private static final int LAST_RESTART = 0xD7;
    private static final int APP0 = 0xE0;
    private static final int APP1 = 0xE1;
    private static final int APP2 = 0xE2;
    private static final int APP14 = 0xEE;

    private static final Set<Integer> TABLES_AND_FRAMES = Set.of(
            0xC0, 0xC1, 0xC2, 0xC3, 0xC4, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCC, 0xCD, 0xCE, 0xCF, 0xDB, 0xDC, 0xDD);

    private static final String JFIF = "JFIF\0";
    private static final int JFIF_BYTES = 14;
    private static final int PREVIEW_SIZE_BYTES = 2;
    private static final String EXIF = "Exif\0\0";
    private static final String COLOUR_PROFILE = "ICC_PROFILE\0";
    private static final String ADOBE = "Adobe";
    private static final int ADOBE_BYTES = 12;

    private final PhotoReader in;
    private final OutputStream out;
    private boolean sawExif;
    private boolean sawPicture;

    private JpegCleaner(PhotoReader in, OutputStream out) {
        this.in = in;
        this.out = out;
    }

    static void clean(PhotoReader in, OutputStream out) throws IOException {
        new JpegCleaner(in, out).clean();
    }

    private void clean() throws IOException {
        if (in.nextByte() != 0xFF || in.nextByte() != START_OF_IMAGE) {
            throw new InputNotAcceptedException();
        }
        writeMarker(START_OF_IMAGE);
        int marker = nextMarker();
        while (marker != END_OF_IMAGE) {
            if (marker == START_OF_IMAGE) {
                throw new InputNotAcceptedException();
            }
            PhotoReader body = in.take(in.number(2, BIG_ENDIAN) - 2);
            if (marker == START_OF_SCAN) {
                sawPicture = true;
                writeSegment(marker, body);
                marker = copyScanUntilNextMarker();
            } else {
                keepWhatDraws(marker, body);
                marker = nextMarker();
            }
        }
        if (!sawPicture) {
            throw new InputNotAcceptedException();
        }
        writeMarker(END_OF_IMAGE);
    }

    private void keepWhatDraws(int marker, PhotoReader body) throws IOException {
        if (TABLES_AND_FRAMES.contains(marker) || marker == APP2 && body.startsWith(COLOUR_PROFILE)) {
            writeSegment(marker, body);
        } else if (marker == APP0 && body.startsWith(JFIF) && body.remaining() >= JFIF_BYTES) {
            writeSegmentStart(marker, JFIF_BYTES);
            body.take(JFIF_BYTES - PREVIEW_SIZE_BYTES).copyTo(out);
            out.write(new byte[PREVIEW_SIZE_BYTES]);
        } else if (marker == APP14 && body.startsWith(ADOBE) && body.remaining() >= ADOBE_BYTES) {
            writeSegment(marker, body.take(ADOBE_BYTES));
        } else if (marker == APP1 && body.startsWith(EXIF) && !sawExif && !sawPicture) {
            sawExif = true;
            body.skip(EXIF.length());
            keepTurning(Turning.of(body.rest()));
        }
    }

    private void keepTurning(int turning) throws IOException {
        if (turning != Turning.NONE) {
            byte[] block = Turning.block(turning);
            writeSegmentStart(APP1, EXIF.length() + block.length);
            for (char letter : EXIF.toCharArray()) {
                out.write(letter);
            }
            out.write(block);
        }
    }

    private int copyScanUntilNextMarker() throws IOException {
        while (in.remaining() > 0) {
            int next = in.nextByte();
            if (next != 0xFF) {
                out.write(next);
                continue;
            }
            int marker = 0xFF;
            while (marker == 0xFF && in.remaining() > 0) {
                marker = in.nextByte();
            }
            if (marker == 0xFF) {
                return END_OF_IMAGE;
            }
            if (marker != 0 && !isRestart(marker)) {
                return marker;
            }
            writeMarker(marker);
        }
        return END_OF_IMAGE;
    }

    private int nextMarker() {
        while (true) {
            int next = in.nextByte();
            while (next != 0xFF) {
                next = in.nextByte();
            }
            while (next == 0xFF) {
                next = in.nextByte();
            }
            if (next > 1 && !isRestart(next)) {
                return next;
            }
        }
    }

    private static boolean isRestart(int marker) {
        return marker >= FIRST_RESTART && marker <= LAST_RESTART;
    }

    private void writeMarker(int marker) throws IOException {
        out.write(0xFF);
        out.write(marker);
    }

    private void writeSegment(int marker, PhotoReader body) throws IOException {
        writeSegmentStart(marker, (int) body.remaining());
        body.copyTo(out);
    }

    private void writeSegmentStart(int marker, int length) throws IOException {
        writeMarker(marker);
        out.write((length + 2) >> 8);
        out.write(length + 2);
    }
}
