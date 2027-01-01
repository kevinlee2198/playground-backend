package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.league.exception.EmptyNameException;
import java.util.regex.Pattern;

public final class CommunityNames {

    private static final String SPACES_AND_CONTROLS = "\\p{Z}\\p{Cc}\\p{Cf}";
    private static final String BLANK_LETTERS = "\\x{115F}\\x{1160}\\x{2800}\\x{3164}\\x{FFA0}";
    private static final String INVISIBLE_MARKS =
            "\\x{034F}\\x{17B4}\\x{17B5}\\x{180B}-\\x{180F}\\x{FE00}-\\x{FE0F}\\x{E0100}-\\x{E01EF}";

    private static final Pattern SHOWS_NOTHING =
            Pattern.compile("[" + SPACES_AND_CONTROLS + BLANK_LETTERS + INVISIBLE_MARKS + "]*");

    private CommunityNames() {}

    public static void requireText(String name) {
        if (name == null || SHOWS_NOTHING.matcher(name).matches()) {
            throw new EmptyNameException();
        }
    }

    public static String stripped(String name, int maxLength) {
        requireText(name);
        String stripped = name.strip();
        if (stripped.length() > maxLength) {
            throw new SizeException();
        }
        return stripped;
    }
}
