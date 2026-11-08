package com.wilton.playground.resource.domain;

import java.nio.charset.StandardCharsets;

/**
 * Builds the {@code Content-Disposition} value S3 is told to serve a download with (RFC 6266 / RFC 8187). The
 * output is printable ASCII only, so no stored filename can inject a header or a parameter.
 */
public final class ContentDispositions {
    private static final int MAX_NAME_BYTES = 150;
    private static final String RFC_8187_ATTR_CHARS_PUNCTUATION = "!#$&+-.^_`|~";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private ContentDispositions() {}

    /**
     * {@code inline} with an ASCII {@code filename} fallback and the exact {@code filename*} in UTF-8. The name is
     * capped at 150 UTF-8 bytes on a code point boundary, keeping its extension unless the extension alone is 150
     * bytes or more, in which case the whole name is cut. The extension already matches the stored format, so
     * nothing else is rewritten.
     */
    public static String inline(String filename) {
        String name = capLength(filename);
        return "inline; filename=\"" + asciiFallback(name) + "\"; filename*=UTF-8''" + percentEncode(name);
    }

    private static String capLength(String name) {
        if (utf8Length(name) <= MAX_NAME_BYTES) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        // An extension that alone fills the cap cannot be kept: cap the whole name as if it had none.
        if (dot >= 0 && utf8Length(name.substring(dot)) >= MAX_NAME_BYTES) {
            dot = -1;
        }
        String base = dot < 0 ? name : name.substring(0, dot);
        String extension = dot < 0 ? "" : name.substring(dot);
        int budget = MAX_NAME_BYTES - utf8Length(extension);

        StringBuilder kept = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < base.length(); ) {
            int codePoint = base.codePointAt(i);
            int size = utf8Length(new String(Character.toChars(codePoint)));
            if (bytes + size > budget) {
                break;
            }
            kept.appendCodePoint(codePoint);
            bytes += size;
            i += Character.charCount(codePoint);
        }
        return kept + extension;
    }

    private static String asciiFallback(String name) {
        StringBuilder out = new StringBuilder();
        name.codePoints().forEach(cp -> {
            boolean safe = cp >= 0x20 && cp <= 0x7E && cp != '"' && cp != '\\' && cp != '%';
            out.append(safe ? (char) cp : '_');
        });
        return out.toString();
    }

    private static String percentEncode(String name) {
        StringBuilder out = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            int value = b & 0xFF;
            if (isAttrChar(value)) {
                out.append((char) value);
            } else {
                out.append('%').append(HEX[value >> 4]).append(HEX[value & 0x0F]);
            }
        }
        return out.toString();
    }

    private static boolean isAttrChar(int value) {
        return (value >= 'A' && value <= 'Z')
                || (value >= 'a' && value <= 'z')
                || (value >= '0' && value <= '9')
                || (value < 0x80 && RFC_8187_ATTR_CHARS_PUNCTUATION.indexOf(value) >= 0);
    }

    private static int utf8Length(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }
}
