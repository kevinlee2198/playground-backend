package com.wilton.playground.resource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UploadFilenameSanitizerTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "photo.png|photo.png",
                "../../etc/passwd|passwd",
                "C:\\Users\\me\\photo.png|photo.png",
                "a\u0000b.png|ab.png",
                "evil\u202Egnp.exe|evilgnp.exe",
                "\uD800name.png|name.png",
                "e\u0301.png|\u00E9.png",
                "a\u2028b\u2029c.png|abc.png",
                "///|upload.png",
                "..|upload.png",
                ".|upload.png",
                "\u0000|upload.png",
                "﻿name.png|name.png",
                "a‍b.png|ab.png",
                " |upload.png",
                "  |upload.png",
                "my photo one.png|my photo one.png",
            })
    void sanitize_png(String input, String expected) {
        assertThat(UploadFilenameSanitizer.sanitize(input, FileFormat.PNG)).isEqualTo(expected);
    }

    @Test
    void blankName_usesFormatExtension() {
        assertThat(UploadFilenameSanitizer.sanitize("   ", FileFormat.JPEG)).isEqualTo("upload.jpg");
    }

    @Test
    void capsAt255CodePoints_withoutSplittingASurrogatePair() {
        String result = UploadFilenameSanitizer.sanitize("\uD83D\uDE00".repeat(300), FileFormat.PNG);

        assertThat(result.codePointCount(0, result.length())).isEqualTo(255);
        assertThat(result).isEqualTo("\uD83D\uDE00".repeat(255));
    }

    @Test
    void surrogatePairEndingExactlyAtTheCap_isKept() {
        String name = "a".repeat(254) + "\uD83D\uDE00" + "b";

        String result = UploadFilenameSanitizer.sanitize(name, FileFormat.PNG);

        assertThat(result).isEqualTo("a".repeat(254) + "\uD83D\uDE00");
    }

    @Test
    void surrogatePairStartingAtTheCap_isDroppedWhole() {
        String name = "a".repeat(255) + "\uD83D\uDE00";

        String result = UploadFilenameSanitizer.sanitize(name, FileFormat.PNG);

        assertThat(result).isEqualTo("a".repeat(255));
    }

    @Test
    void whitespaceLeftAtTheCut_isTrimmed() {
        String name = "a".repeat(254) + " b";

        String result = UploadFilenameSanitizer.sanitize(name, FileFormat.PNG);

        assertThat(result).isEqualTo("a".repeat(254));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "photo.jpg|PNG|photo.png",
                "photo|PNG|photo.png",
                ".jpg|PNG|.jpg.png",
                "a.b.jpeg|WEBP|a.b.webp",
            })
    void withExtension_replacesOrAppendsTheExtension(String name, FileFormat format, String expected) {
        assertThat(UploadFilenameSanitizer.withExtension(name, format)).isEqualTo(expected);
    }

    @Test
    void withExtension_capsTheBaseAt255CodePoints() {
        String result = UploadFilenameSanitizer.withExtension("😀".repeat(260) + ".jpg", FileFormat.PNG);

        assertThat(result.codePointCount(0, result.length())).isEqualTo(255);
        assertThat(result).endsWith(".png");
        assertThat(result.substring(0, result.length() - 4)).isEqualTo("😀".repeat(251));
    }
}
