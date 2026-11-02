package com.wilton.playground.resource.domain;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Cleans a client-declared filename for display only; it never reaches the storage key. */
public final class UploadFilenameSanitizer {

    private static final int MAX_CODE_POINTS = 255;

    /** Control, format, surrogate, private-use and unassigned code points, plus the line and paragraph separators. */
    private static final Pattern UNSAFE = Pattern.compile("[\\p{C}\\p{Zl}\\p{Zp}]");

    private UploadFilenameSanitizer() {}

    public static String sanitize(String filename, FileFormat format) {
        String normalized = Normalizer.normalize(filename, Normalizer.Form.NFC);
        String baseName = normalized.substring(Math.max(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\')) + 1);
        String cleaned = UNSAFE.matcher(baseName).replaceAll("").strip();

        if (cleaned.isBlank() || cleaned.equals(".") || cleaned.equals("..")) {
            return "upload." + format.extension();
        }
        if (cleaned.codePointCount(0, cleaned.length()) > MAX_CODE_POINTS) {
            return cleaned.substring(0, cleaned.offsetByCodePoints(0, MAX_CODE_POINTS))
                    .strip();
        }
        return cleaned;
    }
}
