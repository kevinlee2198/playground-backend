package com.wilton.playground.resource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ContentDispositionsTest {

    private static Stream<Arguments> rows() {
        return Stream.of(
                Arguments.of("photo.png", "inline; filename=\"photo.png\"; filename*=UTF-8''photo.png"),
                Arguments.of("résumé.png", "inline; filename=\"r_sum_.png\"; filename*=UTF-8''r%C3%A9sum%C3%A9.png"),
                Arguments.of("a\"b\\c;d.png", "inline; filename=\"a_b_c;d.png\"; filename*=UTF-8''a%22b%5Cc%3Bd.png"),
                Arguments.of("😀.png", "inline; filename=\"_.png\"; filename*=UTF-8''%F0%9F%98%80.png"),
                Arguments.of("a\r\nb.png", "inline; filename=\"a__b.png\"; filename*=UTF-8''a%0D%0Ab.png"),
                Arguments.of("clip.mov", "inline; filename=\"clip.mov\"; filename*=UTF-8''clip.mov"));
    }

    @ParameterizedTest
    @MethodSource("rows")
    void inline_encodesFallbackAndRfc8187Name(String filename, String expected) {
        assertThat(ContentDispositions.inline(filename)).isEqualTo(expected);
    }

    private static Stream<String> hostileNames() {
        return Stream.of(
                "a\u0000b.png",
                "a\u007Fb.png",
                "a\tb.png",
                "a b.png",
                "a\uD800b.png",
                "́́́́.png",
                ".png",
                "a." + "x".repeat(200),
                "😀".repeat(100),
                "a\"b\\c%d.png");
    }

    @ParameterizedTest
    @MethodSource("hostileNames")
    void everyOutput_isPrintableAscii_withNoQuoteOrBackslashInsideTheFallback(String filename) {
        String header = ContentDispositions.inline(filename);

        assertThat(header).matches("^[\\x20-\\x7E]*$");
        String fallback = header.substring("inline; filename=\"".length(), header.indexOf("\"; filename*=UTF-8''"));
        assertThat(fallback).doesNotContain("\"").doesNotContain("\\");
    }

    private static String decodedFilenameStar(String header) {
        String encoded = header.substring(header.indexOf("filename*=UTF-8''") + "filename*=UTF-8''".length());
        return URLDecoder.decode(encoded.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    @Test
    void extensionLongerThanTheCap_stillCapsTheWholeName_keepingABase() {
        String decoded = decodedFilenameStar(ContentDispositions.inline("a." + "x".repeat(200)));

        assertThat(decoded.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(150);
        assertThat(decoded).startsWith("a.");
    }

    @Test
    void dotOnlyNameWithHugeExtension_isCappedAt150Bytes() {
        String decoded = decodedFilenameStar(ContentDispositions.inline("." + "x".repeat(200)));

        assertThat(decoded.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(150);
    }

    @Test
    void longName_isCappedAt150Utf8Bytes_onACodePointBoundary_keepingTheExtension() {
        String header = ContentDispositions.inline("😀".repeat(100) + ".png");

        String encoded = header.substring(header.indexOf("filename*=UTF-8''") + "filename*=UTF-8''".length());
        String decoded = URLDecoder.decode(encoded.replace("+", "%2B"), StandardCharsets.UTF_8);

        assertThat(decoded.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(150);
        assertThat(decoded).endsWith(".png");
        // 4 bytes per emoji: 146 bytes of base fits 36 whole code points; a split would leave U+FFFD or a surrogate
        assertThat(decoded).isEqualTo("😀".repeat(36) + ".png");
        assertThat(decoded).doesNotContain("�");
        assertThat(decoded.codePoints().noneMatch(cp -> cp >= 0xD800 && cp <= 0xDFFF))
                .isTrue();
    }

    @Test
    void nameWithinTheCap_isNotTruncated() {
        String name = "a".repeat(146) + ".png";

        assertThat(ContentDispositions.inline(name)).contains("filename=\"" + name + "\"");
    }

    @Test
    void longNameWithoutExtension_isCappedAsAWhole() {
        String header = ContentDispositions.inline("😀".repeat(100));

        assertThat(header)
                .isEqualTo(
                        "inline; filename=\"" + "_".repeat(37) + "\"; filename*=UTF-8''" + "%F0%9F%98%80".repeat(37));
    }
}
