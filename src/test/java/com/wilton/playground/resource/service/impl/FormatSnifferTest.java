package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.wilton.playground.resource.domain.FileFormat;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class FormatSnifferTest {

    private final FormatSniffer sniffer = new FormatSniffer();

    static Stream<Arguments> recognised() {
        return Stream.of(
                Arguments.of("png", SniffFixtures.png(), FileFormat.PNG),
                Arguments.of("apng", SniffFixtures.apng(), FileFormat.PNG),
                Arguments.of("jpeg", SniffFixtures.jpeg(), FileFormat.JPEG),
                Arguments.of("gif", SniffFixtures.gif(), FileFormat.GIF),
                Arguments.of("webp", SniffFixtures.webp(), FileFormat.WEBP),
                Arguments.of("mp4 isom", SniffFixtures.ftyp("isom", "isom", "iso2", "avc1", "mp41"), FileFormat.MP4),
                Arguments.of("mp4 mp42", SniffFixtures.ftyp("mp42", "mp42", "isom"), FileFormat.MP4),
                Arguments.of("m4v", SniffFixtures.ftyp("M4V ", "M4V ", "mp42"), FileFormat.MP4),
                Arguments.of("mov qt", SniffFixtures.ftyp("qt  ", "qt  "), FileFormat.QUICKTIME),
                Arguments.of("webm", SniffFixtures.ebml("webm"), FileFormat.WEBM),
                Arguments.of("legacy mov without ftyp", SniffFixtures.quicktimeWithoutFtyp(), FileFormat.QUICKTIME),
                Arguments.of(
                        "unknown major, compatible mp42", SniffFixtures.ftyp("XXXX", "XXXX", "mp42"), FileFormat.MP4),
                Arguments.of(
                        "unknown major, compatible qt",
                        SniffFixtures.ftyp("XXXX", "XXXX", "qt  "),
                        FileFormat.QUICKTIME),
                Arguments.of(
                        "ftyp size beyond prefix, brands that fit are read",
                        withFtypSize(SniffFixtures.ftyp("XXXX", "XXXX", "mp42"), 64),
                        FileFormat.MP4),
                Arguments.of(
                        "major mp4 wins over compatible qt",
                        SniffFixtures.ftyp("isom", "isom", "qt  "),
                        FileFormat.MP4),
                Arguments.of(
                        "compatible qt wins over compatible mp4",
                        SniffFixtures.ftyp("XXXX", "XXXX", "mp42", "qt  "),
                        FileFormat.QUICKTIME),
                Arguments.of(
                        "webm with 8-byte size beyond int range, body clamped to prefix",
                        concat(
                                new byte[] {
                                    0x1A,
                                    0x45,
                                    (byte) 0xDF,
                                    (byte) 0xA3,
                                    0x01,
                                    (byte) 0xFF,
                                    (byte) 0xFF,
                                    (byte) 0xFF,
                                    (byte) 0xFF,
                                    (byte) 0xFF,
                                    (byte) 0xFF,
                                    (byte) 0xFE
                                },
                                SniffFixtures.element(new byte[] {0x42, (byte) 0x82}, ascii("webm"))),
                        FileFormat.WEBM),
                Arguments.of(
                        "webm with DocType after unknown child",
                        SniffFixtures.ebmlHeader(
                                SniffFixtures.element(new byte[] {(byte) 0xEC}, new byte[] {1, 2, 3}),
                                SniffFixtures.element(new byte[] {0x42, (byte) 0x82}, ascii("webm"))),
                        FileFormat.WEBM));
    }

    static Stream<Arguments> rejected() {
        return Stream.of(
                Arguments.of("matroska", SniffFixtures.ebml("matroska")),
                Arguments.of("ftyp size 0", withFtypSize(SniffFixtures.ftyp("isom", "isom"), 0)),
                Arguments.of("avif", SniffFixtures.ftyp("avif", "avif", "mif1", "miaf")),
                Arguments.of("isom listing mif1", SniffFixtures.ftyp("isom", "isom", "mif1")),
                Arguments.of("RIFF WAVE", concat(ascii("RIFF"), new byte[4], ascii("WAVEfmt "))),
                Arguments.of("truncated DocType value", truncatedDocType()),
                Arguments.of("8-byte VINT size beyond prefix", new byte[] {
                    0x1A,
                    0x45,
                    (byte) 0xDF,
                    (byte) 0xA3,
                    0x01,
                    0x00,
                    0x00,
                    0x00,
                    0x7F,
                    (byte) 0xFF,
                    (byte) 0xFF,
                    (byte) 0xFF
                }),
                Arguments.of(
                        "unknown-size EBML header followed by a complete webm DocType",
                        concat(
                                new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, (byte) 0xFF},
                                SniffFixtures.element(new byte[] {0x42, (byte) 0x82}, ascii("webm")))),
                Arguments.of(
                        "RIFF WEBP polyglot with HTML chunk", concat(ascii("RIFF"), new byte[4], ascii("WEBP<htm"))),
                Arguments.of("heic", SniffFixtures.heic()),
                Arguments.of("heic mif1 major", SniffFixtures.ftyp("mif1", "mif1", "heic")),
                Arguments.of("html", SniffFixtures.html()),
                Arguments.of("svg", SniffFixtures.svg()),
                Arguments.of("pdf", SniffFixtures.pdf()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recognised")
    void recognisedFormat_isMapped(String name, byte[] prefix, FileFormat expected) {
        assertThat(sniffer.sniff(prefix)).contains(expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejected")
    void unsupportedFormat_isEmpty(String name, byte[] prefix) {
        assertThat(sniffer.sniff(prefix)).isEqualTo(Optional.empty());
    }

    @Test
    void neverThrows_onNullTruncatedOrRandomInput() {
        assertThatCode(() -> sniffer.sniff(null)).as("null").doesNotThrowAnyException();
        assertNeverThrows("empty", new byte[0]);
        Stream.of(recognised(), rejected()).flatMap(s -> s).forEach(args -> {
            byte[] fixture = (byte[]) args.get()[1];
            for (int length = 0; length <= fixture.length; length++) {
                assertNeverThrows("truncated " + args.get()[0], Arrays.copyOf(fixture, length));
            }
        });
        Random random = new Random(42);
        for (int i = 0; i < 1000; i++) {
            byte[] bytes = new byte[64];
            random.nextBytes(bytes);
            assertNeverThrows("random #" + i, bytes);
        }
        byte[] ftypPrefix = {0, 0, 0, 0x40, 'f', 't', 'y', 'p'};
        byte[] ebmlPrefix = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};
        for (int i = 0; i < 1000; i++) {
            byte[] body = new byte[64];
            random.nextBytes(body);
            assertNeverThrows("random ftyp body #" + i, concat(ftypPrefix, body));
            assertNeverThrows("random ebml body #" + i, concat(ebmlPrefix, body));
        }
    }

    private void assertNeverThrows(String caseName, byte[] bytes) {
        assertThatCode(() -> sniffer.sniff(bytes))
                .as("%s, length=%d", caseName, bytes.length)
                .doesNotThrowAnyException();
    }

    /** A header whose DocType is the last element, with the final two bytes of its value cut off. */
    private static byte[] truncatedDocType() {
        byte[] full = SniffFixtures.ebmlHeader(SniffFixtures.element(new byte[] {0x42, (byte) 0x82}, ascii("webm")));
        return Arrays.copyOf(full, full.length - 2);
    }

    private static byte[] withFtypSize(byte[] ftyp, int size) {
        byte[] copy = ftyp.clone();
        copy[0] = (byte) (size >>> 24);
        copy[1] = (byte) (size >>> 16);
        copy[2] = (byte) (size >>> 8);
        copy[3] = (byte) size;
        return copy;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    @Test
    void emptyPrefix_isEmpty() {
        assertThat(sniffer.sniff(new byte[0])).isEmpty();
    }

    @Test
    void truncatedSignature_isEmpty() {
        assertThat(sniffer.sniff(Arrays.copyOf(SniffFixtures.png(), 4))).isEmpty();
    }
}
