package com.wilton.playground.league.shared.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.EmptyNameException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CommunityNamesTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                " \t\n",
                "\u00A0",
                "\u3000",
                "\u200B",
                "\u200D",
                "\u2060",
                "\uFEFF",
                "\u00AD",
                "\u202E",
                "\u034F",
                "\u115F\u1160",
                "\u17B4",
                "\u180B",
                "\u2800",
                "\u3164",
                "\uFE0F",
                "\uFFA0",
                "\uDB40\uDD00",
                " \u00A0\u200B\u3164 "
            })
    void aNameThatShowsNothing_isRefused(String name) {
        assertThatThrownBy(() -> CommunityNames.requireText(name)).isInstanceOf(EmptyNameException.class);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Hoops",
                " Hoops\u00A0",
                "7",
                "!",
                "Лига",
                "東京",
                "한국",
                "\u1112\u1161\u11AB",
                "نیم\u200Cفاصله",
                "हिन्दी",
                "ភាសាខ្មែរ",
                "ᠮᠣᠩᠭᠣᠯ",
                "🏀",
                "❤\uFE0F",
                "👨\u200D👩\u200D👧"
            })
    void aNameThatShowsSomething_isAccepted(String name) {
        assertThatCode(() -> CommunityNames.requireText(name)).doesNotThrowAnyException();
    }
}
