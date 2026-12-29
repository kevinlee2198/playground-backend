package com.wilton.playground.resource.service.impl;

import static java.nio.ByteOrder.LITTLE_ENDIAN;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;

final class WebpCleaner {

    private static final String RIFF = "RIFF";
    private static final String WEBP = "WEBP";
    private static final String FEATURES = "VP8X";
    private static final String FRAME = "ANMF";
    private static final String EXIF = "EXIF";
    private static final String JPEG_EXIF_HEADING = "Exif\0\0";

    private static final Set<String> PICTURE = Set.of("VP8 ", "VP8L", FRAME);
    private static final Set<String> KEPT = Set.of("VP8 ", "VP8L", "ALPH", "ANIM", "ICCP");
    private static final Set<String> KEPT_IN_A_FRAME = Set.of("VP8 ", "VP8L", "ALPH");

    private static final int PROFILE_ALPHA_AND_ANIMATION = 0b0011_0010;
    private static final int EXIF_FLAG = 0b0000_1000;
    private static final int CANVAS_BYTES = 6;
    private static final int FRAME_HEADER_BYTES = 16;

    private WebpCleaner() {}

    static void clean(PhotoReader in, OutputStream out) throws IOException {
        if (!in.text(4).equals(RIFF)) {
            throw new InputNotAcceptedException();
        }
        PhotoReader chunks = in.take(in.number(4, LITTLE_ENDIAN));
        if (!chunks.text(4).equals(WEBP)) {
            throw new InputNotAcceptedException();
        }
        if (!hasPicture(chunks.lookAhead())) {
            throw new InputNotAcceptedException();
        }
        int turning = turningOf(chunks.lookAhead());

        long length = WEBP.length() + writeChunks(chunks.lookAhead(), turning, OutputStream.nullOutputStream());
        writeChunkStart(RIFF, length, out);
        out.write(ascii(WEBP));
        writeChunks(chunks, turning, out);
    }

    private static boolean hasPicture(PhotoReader chunks) {
        while (chunks.remaining() > 0) {
            if (PICTURE.contains(Chunk.next(chunks).type())) {
                return true;
            }
        }
        return false;
    }

    private static int turningOf(PhotoReader chunks) {
        int turning = Turning.NONE;
        boolean hasExif = false;
        while (chunks.remaining() > 0) {
            Chunk chunk = Chunk.next(chunks);
            if (chunk.type().equals(FEATURES)) {
                hasExif = (chunk.data().nextByte() & EXIF_FLAG) != 0;
            } else if (chunk.type().equals(EXIF) && hasExif) {
                PhotoReader exif = chunk.data();
                if (exif.startsWith(JPEG_EXIF_HEADING)) {
                    exif.skip(JPEG_EXIF_HEADING.length());
                }
                turning = Turning.of(exif);
                hasExif = false;
            }
        }
        return turning;
    }

    private static long writeChunks(PhotoReader chunks, int turning, OutputStream out) throws IOException {
        long written = 0;
        boolean turningIsMissing = turning != Turning.NONE;
        while (chunks.remaining() > 0) {
            Chunk chunk = Chunk.next(chunks);
            if (KEPT.contains(chunk.type())) {
                written += writeChunk(chunk, out);
            } else if (chunk.type().equals(FEATURES)) {
                written += writeFeatures(chunk.data(), turning, out);
            } else if (chunk.type().equals(FRAME)) {
                written += writeFrame(chunk.data(), out);
            } else if (chunk.type().equals(EXIF) && turningIsMissing) {
                turningIsMissing = false;
                byte[] block = Turning.block(turning);
                writeChunkStart(EXIF, block.length, out);
                out.write(block);
                written += Chunk.HEADER_BYTES + block.length;
            }
        }
        return written;
    }

    private static long writeFeatures(PhotoReader data, int turning, OutputStream out) throws IOException {
        int flags = data.nextByte() & PROFILE_ALPHA_AND_ANIMATION;
        data.skip(3);
        writeChunkStart(FEATURES, 4 + CANVAS_BYTES, out);
        out.write(turning == Turning.NONE ? flags : flags | EXIF_FLAG);
        out.write(new byte[3]);
        data.take(CANVAS_BYTES).copyTo(out);
        return Chunk.HEADER_BYTES + 4 + CANVAS_BYTES;
    }

    private static long writeFrame(PhotoReader data, OutputStream out) throws IOException {
        PhotoReader header = data.take(FRAME_HEADER_BYTES);
        long length = FRAME_HEADER_BYTES + writeFrameParts(data.lookAhead(), OutputStream.nullOutputStream());
        writeChunkStart(FRAME, length, out);
        header.copyTo(out);
        writeFrameParts(data, out);
        return Chunk.HEADER_BYTES + length;
    }

    private static long writeFrameParts(PhotoReader parts, OutputStream out) throws IOException {
        long written = 0;
        while (parts.remaining() > 0) {
            Chunk part = Chunk.next(parts);
            if (KEPT_IN_A_FRAME.contains(part.type())) {
                written += writeChunk(part, out);
            }
        }
        return written;
    }

    private static long writeChunk(Chunk chunk, OutputStream out) throws IOException {
        long length = chunk.data().remaining();
        writeChunkStart(chunk.type(), length, out);
        chunk.data().copyTo(out);
        if (length % 2 == 1) {
            out.write(0);
        }
        return Chunk.HEADER_BYTES + length + length % 2;
    }

    private static void writeChunkStart(String type, long length, OutputStream out) throws IOException {
        out.write(ascii(type));
        out.write(
                ByteBuffer.allocate(4).order(LITTLE_ENDIAN).putInt((int) length).array());
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private record Chunk(String type, PhotoReader data) {

        static final int HEADER_BYTES = 8;

        static Chunk next(PhotoReader chunks) {
            String type = chunks.text(4);
            long length = chunks.number(4, LITTLE_ENDIAN);
            PhotoReader data = chunks.take(length);
            if (length % 2 == 1 && chunks.remaining() > 0) {
                chunks.nextByte();
            }
            return new Chunk(type, data);
        }
    }
}
