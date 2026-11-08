package com.wilton.playground.resource.domain;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Cleans a client-declared filename for display only; it never reaches the storage key. */
public final class UploadFilenameSanitizer {

    private static final int MAX_CODE_POINTS = 255;

    /** Control, format, surrogate, private-use and unassigned code points, plus the line and paragraph separators. */
    private static final Pattern UNSAFE = Pattern.compile("[\\p{C}\\p{Zl}\\p{Zp}]");

    /** A name of Unicode space separators (NBSP, U+2007, U+202F) only; {@code strip()} does not treat these as blank. */
    private static final Pattern SPACE_SEPARATORS_ONLY = Pattern.compile("[\\p{Zs}]+");

    private UploadFilenameSanitizer() {}

    public static String sanitize(String filename, FileFormat format) {
        String normalized = Normalizer.normalize(filename, Normalizer.Form.NFC);
        String baseName = normalized.substring(Math.max(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\')) + 1);
        String cleaned = UNSAFE.matcher(baseName).replaceAll("").strip();

        if (cleaned.isBlank()
                || SPACE_SEPARATORS_ONLY.matcher(cleaned).matches()
                || cleaned.equals(".")
                || cleaned.equals("..")) {
            return "upload." + format.extension();
        }
        return capCodePoints(cleaned, MAX_CODE_POINTS);
    }

    /**
     * Gives an already-sanitized stored name the extension of the detected format: the text after the last
     * {@code .} is replaced, or the extension is appended when there is no dot or the only dot starts the name.
     * The whole result stays within the code point cap, which is taken from the base.
     */
    public static String withExtension(String filename, FileFormat format) {
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String suffix = "." + format.extension();
        String cappedBase = capCodePoints(base, MAX_CODE_POINTS - suffix.length());
        return cappedBase + suffix;
    }

    private static String capCodePoints(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) > maxCodePoints) {
            return value.substring(0, value.offsetByCodePoints(0, maxCodePoints))
                    .strip();
        }
        return value;
    }
}
