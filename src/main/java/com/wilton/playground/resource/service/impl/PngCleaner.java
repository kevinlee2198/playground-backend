package com.wilton.playground.resource.service.impl;

import static java.nio.ByteOrder.BIG_ENDIAN;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.zip.CRC32;

final class PngCleaner {

    private static final long SIGNATURE = 0x89504E470D0A1A0AL;
    private static final String HEADER = "IHDR";
    private static final String PICTURE = "IDAT";
    private static final String EXIF = "eXIf";
    private static final String END = "IEND";

    private static final Set<String> KEPT = Set.of(
            HEADER, "PLTE", "tRNS", PICTURE, "iCCP", "sRGB", "gAMA", "cHRM", "sBIT", "cICP", "mDCV", "cLLI", "bKGD",
            "pHYs", "acTL", "fcTL", "fdAT");

    private PngCleaner() {}

    static void clean(PhotoReader in, OutputStream out) throws IOException {
        if (in.number(8, BIG_ENDIAN) != SIGNATURE) {
            throw new InputNotAcceptedException();
        }
        out.write(ByteBuffer.allocate(8).putLong(SIGNATURE).array());

        boolean sawHeader = false;
        boolean sawPicture = false;
        boolean sawExif = false;
        while (true) {
            PhotoReader chunk = in.lookAhead();
            long length = in.number(4, BIG_ENDIAN);
            String type = in.text(4);
            PhotoReader data = in.take(length);
            in.skip(4);

            sawHeader |= type.equals(HEADER);
            if (!sawHeader) {
                throw new InputNotAcceptedException();
            }
            sawPicture |= type.equals(PICTURE);
            if (type.equals(END)) {
                break;
            }
            if (KEPT.contains(type)) {
                chunk.take(length + 12).copyTo(out);
            } else if (type.equals(EXIF) && !sawExif) {
                sawExif = true;
                int turning = Turning.of(data);
                if (turning != Turning.NONE) {
                    writeChunk(EXIF, Turning.block(turning), out);
                }
            }
        }
        if (!sawPicture) {
            throw new InputNotAcceptedException();
        }
        writeChunk(END, new byte[0], out);
    }

    private static void writeChunk(String type, byte[] data, OutputStream out) throws IOException {
        byte[] typeAndData = ByteBuffer.allocate(4 + data.length)
                .put(type.getBytes(StandardCharsets.ISO_8859_1))
                .put(data)
                .array();
        CRC32 checksum = new CRC32();
        checksum.update(typeAndData);
        out.write(ByteBuffer.allocate(4).putInt(data.length).array());
        out.write(typeAndData);
        out.write(ByteBuffer.allocate(4).putInt((int) checksum.getValue()).array());
    }
}
