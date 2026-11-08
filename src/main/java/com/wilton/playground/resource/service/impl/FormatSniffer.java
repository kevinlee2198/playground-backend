package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.FileFormat;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Detects a file's format from its leading bytes, recognising only the formats in {@link FileFormat}. Stateless,
 * does no I/O, reads only within the given array and never throws: anything malformed or unrecognised is empty.
 */
@Component
public class FormatSniffer {

    /** How many leading bytes callers should read; enough for every signature and the EBML DocType. */
    public static final int WINDOW_BYTES = 8 * 1024;

    private static final Set<String> MP4_BRANDS = Set.of(
            "isom", "iso2", "iso3", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "M4V ", "M4VH", "M4VP", "dash");
    private static final Set<String> IMAGE_BRANDS =
            Set.of("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1", "avif", "avis");
    private static final String QUICKTIME_BRAND = "qt  ";
    private static final Set<String> LEGACY_QUICKTIME_ATOMS = Set.of("moov", "mdat", "wide", "pnot");

    private static final int FTYP_MIN_SIZE = 16;
    private static final int EBML_DOCTYPE_ID = 0x4282;

    /** The format the bytes' signature identifies, or empty when it is unrecognised, unsupported or malformed. */
    public Optional<FileFormat> sniff(byte[] prefix) {
        if (prefix == null) {
            return Optional.empty();
        }
        if (startsWith(prefix, 0, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(FileFormat.JPEG);
        }
        if (startsWith(prefix, 0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(FileFormat.PNG);
        }
        if (asciiAt(prefix, 0, "GIF87a") || asciiAt(prefix, 0, "GIF89a")) {
            return Optional.of(FileFormat.GIF);
        }
        // The WebP spec requires the first chunk to be VP8, VP8L or VP8X, which also rules out RIFF/HTML polyglots.
        if (asciiAt(prefix, 0, "RIFF")
                && asciiAt(prefix, 8, "WEBP")
                && (asciiAt(prefix, 12, "VP8 ") || asciiAt(prefix, 12, "VP8L") || asciiAt(prefix, 12, "VP8X"))) {
            return Optional.of(FileFormat.WEBP);
        }
        if (asciiAt(prefix, 4, "ftyp")) {
            return sniffIsoBmff(prefix);
        }
        if (prefix.length >= 8 && LEGACY_QUICKTIME_ATOMS.contains(ascii(prefix, 4))) {
            return Optional.of(FileFormat.QUICKTIME);
        }
        if (startsWith(prefix, 0, 0x1A, 0x45, 0xDF, 0xA3)) {
            return sniffEbml(prefix);
        }
        return Optional.empty();
    }

    private static Optional<FileFormat> sniffIsoBmff(byte[] prefix) {
        long size = readUint32(prefix, 0);
        if (size < FTYP_MIN_SIZE || prefix.length < 12) {
            return Optional.empty();
        }
        int end = (int) Math.min(size, prefix.length);
        String major = ascii(prefix, 8);
        boolean imageBrand = IMAGE_BRANDS.contains(major);
        boolean compatibleQuickTime = false;
        boolean compatibleMp4 = false;
        // Offset 12..16 is the minor version; compatible brands start at 16.
        for (int offset = 16; offset + 4 <= end; offset += 4) {
            String brand = ascii(prefix, offset);
            imageBrand |= IMAGE_BRANDS.contains(brand);
            compatibleQuickTime |= QUICKTIME_BRAND.equals(brand);
            compatibleMp4 |= MP4_BRANDS.contains(brand);
        }
        if (QUICKTIME_BRAND.equals(major)) {
            return Optional.of(FileFormat.QUICKTIME);
        }
        if (imageBrand) {
            return Optional.empty();
        }
        if (MP4_BRANDS.contains(major)) {
            return Optional.of(FileFormat.MP4);
        }
        if (compatibleQuickTime) {
            return Optional.of(FileFormat.QUICKTIME);
        }
        return compatibleMp4 ? Optional.of(FileFormat.MP4) : Optional.empty();
    }

    /** Walks the EBML header's children for DocType; {@code webm} is WebM, everything else is refused. */
    private static Optional<FileFormat> sniffEbml(byte[] prefix) {
        int sizeOffset = 4;
        Vint header = readVint(prefix, sizeOffset, false);
        if (header == null || header.unknownSize()) {
            return Optional.empty();
        }
        long bodyStart = sizeOffset + header.length();
        long bodyEnd = Math.min(bodyStart + header.value(), prefix.length);
        long pos = bodyStart;
        while (pos < bodyEnd) {
            Vint id = readVint(prefix, (int) pos, true);
            if (id == null || id.length() > 4) {
                return Optional.empty();
            }
            long sizePos = pos + id.length();
            if (sizePos >= bodyEnd) {
                return Optional.empty();
            }
            Vint size = readVint(prefix, (int) sizePos, false);
            if (size == null || size.unknownSize()) {
                return Optional.empty();
            }
            long valueStart = sizePos + size.length();
            long valueEnd = valueStart + size.value();
            if (valueEnd > bodyEnd) {
                return Optional.empty();
            }
            if (id.value() == EBML_DOCTYPE_ID) {
                String docType = new String(prefix, (int) valueStart, (int) size.value(), StandardCharsets.ISO_8859_1);
                return "webm".equals(docType) ? Optional.of(FileFormat.WEBM) : Optional.empty();
            }
            pos = valueEnd;
        }
        return Optional.empty();
    }

    /** An EBML variable-length integer: its value, its encoded byte length, and whether every value bit is set. */
    private record Vint(long value, int length, boolean unknownSize) {}

    /**
     * Reads an EBML variable-length integer at {@code offset}, or returns null if malformed or truncated. With
     * {@code keepMarker} the length-marker bit stays in the value (element IDs).
     */
    private static Vint readVint(byte[] data, int offset, boolean keepMarker) {
        if (offset >= data.length) {
            return null;
        }
        int first = data[offset] & 0xFF;
        if (first == 0) {
            return null;
        }
        int length = Integer.numberOfLeadingZeros(first) - 24 + 1;
        if (offset + length > data.length) {
            return null;
        }
        long value = keepMarker ? first : first & (0xFF >> length);
        boolean allOnes = (first & (0xFF >> length)) == (0xFF >> length);
        for (int i = 1; i < length; i++) {
            int b = data[offset + i] & 0xFF;
            value = (value << 8) | b;
            allOnes &= b == 0xFF;
        }
        return new Vint(value, length, !keepMarker && allOnes);
    }

    private static boolean startsWith(byte[] data, int offset, int... expected) {
        if (offset + expected.length > data.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((data[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean asciiAt(byte[] data, int offset, String expected) {
        if (offset + expected.length() > data.length) {
            return false;
        }
        for (int i = 0; i < expected.length(); i++) {
            if (data[offset + i] != (byte) expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static String ascii(byte[] data, int offset) {
        return new String(data, offset, 4, StandardCharsets.ISO_8859_1);
    }

    private static long readUint32(byte[] data, int offset) {
        if (offset + 4 > data.length) {
            return -1;
        }
        return ((data[offset] & 0xFFL) << 24)
                | ((data[offset + 1] & 0xFFL) << 16)
                | ((data[offset + 2] & 0xFFL) << 8)
                | (data[offset + 3] & 0xFFL);
    }
}
