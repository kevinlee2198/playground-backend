package com.wilton.playground.resource.service.impl;

import static com.wilton.playground.resource.service.impl.PhotoFixtures.ascii;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.bytes;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.chunk;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.concat;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.riff;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.riffChunk;
import static com.wilton.playground.resource.service.impl.PhotoFixtures.segment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.sun.management.ThreadMXBean;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.resource.domain.FileFormat;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

@Timeout(60)
class PhotoCleanerTest {

    private static final int TURNED = 6;
    private static final int NOT_TURNED = 1;
    private static final int TEN_MIB = 10 * 1024 * 1024;

    @TempDir
    private Path folder;

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void whereWhenAndWithWhatAPhotoWasTaken_isGone(FileFormat format) throws IOException {
        byte[] sent = PhotoFixtures.asSent(format, TURNED);
        PhotoJudge before = PhotoJudge.read(sent);
        assertThat(before.hasPosition()).isTrue();
        assertThat(before.hasPreview()).isEqualTo(format != FileFormat.GIF);
        assertThat(before.words()).contains(PhotoFixtures.PLACE, PhotoFixtures.CAMERA, PhotoFixtures.TIME);
        assertThat(latin(sent)).contains(PhotoFixtures.NOTE);

        byte[] clean = clean(format, sent);

        PhotoJudge after = PhotoJudge.read(clean);
        assertThat(after.hasPosition()).isFalse();
        assertThat(after.hasPreview()).isFalse();
        assertThat(after.words()).doesNotContain(PhotoFixtures.WORDS);
        assertThat(latin(clean)).doesNotContain(PhotoFixtures.WORDS);
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void everythingThatDrawsThePicture_staysByteForByte(FileFormat format) throws IOException {
        assertThat(clean(format, PhotoFixtures.asSent(format, TURNED)))
                .isEqualTo(PhotoFixtures.cleaned(format, TURNED));
        assertThat(clean(format, PhotoFixtures.asSent(format, NOT_TURNED)))
                .isEqualTo(PhotoFixtures.cleaned(format, NOT_TURNED));
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "GIF"})
    void thePictureLooksTheSame(FileFormat format) throws IOException {
        byte[] sent = PhotoFixtures.asSent(format, TURNED);

        List<int[]> pixels = pixels(clean(format, sent));

        assertThat(pixels).hasSize(format == FileFormat.GIF ? 2 : 1);
        assertThat(pixels).usingRecursiveComparison().isEqualTo(pixels(sent).subList(0, pixels.size()));
        assertThat(pixels.getFirst()).hasSizeGreaterThan(1000);
    }

    static Stream<Arguments> turnings() {
        return Stream.of(FileFormat.JPEG, FileFormat.PNG, FileFormat.WEBP)
                .flatMap(format -> Stream.of(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN)
                        .flatMap(order ->
                                IntStream.rangeClosed(1, 8).mapToObj(turning -> arguments(format, order, turning))));
    }

    @ParameterizedTest
    @MethodSource("turnings")
    void aTurnedPhotoStaysTurned_andOneThatIsNotTurnedSaysNothing(FileFormat format, ByteOrder order, int turning)
            throws IOException {
        byte[] sent = PhotoFixtures.asSent(format, turning, order);
        assertThat(PhotoJudge.read(sent).turning()).isEqualTo(turning);

        PhotoJudge after = PhotoJudge.read(clean(format, sent));

        assertThat(after.turning()).isEqualTo(turning == NOT_TURNED ? null : (Integer) turning);
        assertThat(after.hasPosition()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP"})
    void theColourProfileStays(FileFormat format) throws IOException {
        byte[] sent = PhotoFixtures.asSent(format, TURNED);
        assertThat(PhotoJudge.read(sent).hasColourProfile()).isTrue();

        assertThat(PhotoJudge.read(clean(format, sent)).hasColourProfile()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void cleaningTwice_givesTheSameFile(FileFormat format) throws IOException {
        byte[] once = clean(format, PhotoFixtures.asSent(format, TURNED));

        assertThat(clean(format, once)).isEqualTo(once);
    }

    @Test
    void anAnimatedPng_staysAnimated() throws IOException {
        assertThat(clean(FileFormat.PNG, PhotoFixtures.animatedPng(PhotoFixtures.pngNote())))
                .isEqualTo(PhotoFixtures.animatedPng());
    }

    @Test
    void anAnimatedWebp_staysAnimated_andItsFramesAreCleaned() throws IOException {
        assertThat(clean(FileFormat.WEBP, PhotoFixtures.animatedWebp(PhotoFixtures.webpNote())))
                .isEqualTo(PhotoFixtures.animatedWebp());
    }

    @Test
    void aTurnedWebp_staysTurned_whenItsTurningIsWrittenAsInAJpeg() throws IOException {
        byte[] plain = PhotoFixtures.plain(FileFormat.WEBP);
        byte[] picture = Arrays.copyOfRange(plain, 12, plain.length);
        byte[] features = riffChunk("VP8X", bytes(0x08, 0, 0, 0), new byte[6]);
        byte[] turning = Turning.block(TURNED);

        assertThat(clean(FileFormat.WEBP, riff(features, picture, riffChunk("EXIF", ascii("Exif\0\0"), turning))))
                .isEqualTo(riff(features, picture, riffChunk("EXIF", turning)));
    }

    @Test
    void aNoteBetweenTheScansOfAProgressiveJpeg_isGone() throws IOException {
        byte[] plain = PhotoFixtures.progressiveJpeg();
        int secondScan = latin(plain).indexOf("\u00FF\u00DA", latin(plain).indexOf("\u00FF\u00DA") + 2);
        byte[] sent = concat(
                Arrays.copyOf(plain, secondScan),
                PhotoFixtures.jpegNote(),
                Arrays.copyOfRange(plain, secondScan, plain.length));

        assertThat(clean(FileFormat.JPEG, sent)).isEqualTo(plain);
    }

    @Test
    void theColourMarkerOfAJpeg_stays_andRestartMarksInThePictureStay() throws IOException {
        byte[] start = bytes(0xFF, 0xD8);
        byte[] colourMarker = segment(0xEE, ascii("Adobe"), bytes(0, 100, 0, 0, 0, 0, 2));
        byte[] scan = concat(
                segment(0xDA, new byte[10]), bytes(1, 0xFF, 0, 2, 0xFF, 0xD0, 3, 0xFF, 0xD7, 4), bytes(0xFF, 0xD9));

        assertThat(clean(
                        FileFormat.JPEG,
                        concat(
                                start,
                                segment(0xEE, ascii(PhotoFixtures.NOTE)),
                                bytes(0xFF, 0xFF),
                                colourMarker,
                                scan,
                                ascii(PhotoFixtures.NOTE))))
                .isEqualTo(concat(start, colourMarker, scan));
    }

    @Test
    void aJpegCutOffInsideThePicture_isAccepted_andEnds() throws IOException {
        byte[] whole = PhotoFixtures.cleaned(FileFormat.JPEG, TURNED);
        byte[] cutOff = Arrays.copyOf(whole, whole.length - 20);

        byte[] clean = clean(FileFormat.JPEG, cutOff);

        assertThat(latin(clean)).startsWith(latin(cutOff).substring(0, cutOff.length - 1));
        assertThat(latin(clean)).endsWith("\u00FF\u00D9");
    }

    @Test
    void aPhotoWhoseTurningCannotBeRead_isCleanedAsNotTurned() throws IOException {
        byte[] plain = PhotoFixtures.plain(FileFormat.PNG);
        byte[] header = Arrays.copyOf(plain, 33);
        byte[] rest = Arrays.copyOfRange(plain, 33, plain.length);

        for (byte[] exif : List.of(
                ascii(PhotoFixtures.NOTE),
                ascii("MM\0*\u00FF\u00FF\u00FF\u00FF"),
                ascii("II*\0\10\0\0\0\u00FF\u00FF"),
                new byte[0])) {
            assertThat(clean(FileFormat.PNG, concat(header, chunk("eXIf", exif), rest)))
                    .isEqualTo(plain);
        }
    }

    static Stream<Arguments> unreadable() {
        byte[] png = PhotoFixtures.plain(FileFormat.PNG);
        byte[] pngStart = Arrays.copyOf(png, 33);
        byte[] jpegStart = bytes(0xFF, 0xD8);
        byte[] jpegScan = segment(0xDA, new byte[10]);
        byte[] gif = PhotoFixtures.plain(FileFormat.GIF);
        byte[] webp = PhotoFixtures.plain(FileFormat.WEBP);
        byte[] huge = bytes(0xFF, 0xFF, 0xFF, 0xFF);
        return Stream.of(
                arguments("a JPEG without its start", FileFormat.JPEG, concat(jpegScan, bytes(1, 2, 0xFF, 0xD9))),
                arguments("a JPEG without a picture", FileFormat.JPEG, concat(jpegStart, bytes(0xFF, 0xD9))),
                arguments("a JPEG that is only a start", FileFormat.JPEG, jpegStart),
                arguments("a JPEG in a JPEG", FileFormat.JPEG, concat(jpegStart, PhotoFixtures.plain(FileFormat.JPEG))),
                arguments(
                        "a JPEG length past the end",
                        FileFormat.JPEG,
                        concat(jpegStart, bytes(0xFF, 0xE1, 0xFF, 0xFF, 1))),
                arguments(
                        "a JPEG length of zero", FileFormat.JPEG, concat(jpegStart, bytes(0xFF, 0xE1, 0, 0), jpegScan)),
                arguments(
                        "a JPEG length of one", FileFormat.JPEG, concat(jpegStart, bytes(0xFF, 0xE1, 0, 1), jpegScan)),
                arguments("a PNG without its start", FileFormat.PNG, Arrays.copyOfRange(png, 8, png.length)),
                arguments(
                        "a PNG without its header",
                        FileFormat.PNG,
                        concat(Arrays.copyOf(png, 8), Arrays.copyOfRange(png, 33, png.length))),
                arguments("a PNG without a picture", FileFormat.PNG, concat(pngStart, chunk("IEND"))),
                arguments("a PNG that is cut off", FileFormat.PNG, Arrays.copyOf(png, png.length - 20)),
                arguments(
                        "a PNG length past the end",
                        FileFormat.PNG,
                        concat(pngStart, huge, ascii("IDAT"), new byte[40])),
                arguments("a GIF without its start", FileFormat.GIF, Arrays.copyOfRange(gif, 6, gif.length)),
                arguments("a GIF without a picture", FileFormat.GIF, concat(ascii("GIF89a"), new byte[7], bytes(0x3B))),
                arguments("a GIF that is cut off", FileFormat.GIF, Arrays.copyOf(gif, gif.length - 20)),
                arguments(
                        "a GIF with half a palette",
                        FileFormat.GIF,
                        concat(ascii("GIF89a"), bytes(0, 0, 0, 0, 0x87, 0, 0), new byte[9])),
                arguments("a WebP without its start", FileFormat.WEBP, Arrays.copyOfRange(webp, 12, webp.length)),
                arguments("a WebP without a picture", FileFormat.WEBP, riff(riffChunk("VP8X", new byte[10]))),
                arguments("a WebP that is cut off", FileFormat.WEBP, Arrays.copyOf(webp, webp.length - 4)),
                arguments(
                        "a WebP length past the end", FileFormat.WEBP, riff(concat(ascii("VP8 "), huge, new byte[40]))),
                arguments(
                        "a WebP frame past its end",
                        FileFormat.WEBP,
                        riff(riffChunk("ANMF", new byte[16], ascii("VP8L"), huge))),
                arguments("a WebP frame too short", FileFormat.WEBP, riff(riffChunk("ANMF", new byte[15]))),
                arguments(
                        "a WebP file size of zero", FileFormat.WEBP, concat(ascii("RIFF"), new byte[4], ascii("WEBP"))),
                arguments("a video", FileFormat.MP4, SniffFixtures.ftyp("isom", "isom")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unreadable")
    void aFileThatCannotBeReadAsItsType_isRefused(String name, FileFormat format, byte[] sent) {
        assertThatThrownBy(() -> clean(format, sent))
                .isExactlyInstanceOf(InputNotAcceptedException.class)
                .hasMessage(new InputNotAcceptedException().getMessage())
                .hasNoCause();
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void aFileCutOffAnywhere_isRefusedOrClean(FileFormat format) throws IOException {
        byte[] sent = PhotoFixtures.asSent(format, TURNED);
        for (int length = 1; length < sent.length; length += 5) {
            assertRefusedOrClean(format, Arrays.copyOf(sent, length));
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void aDamagedFile_isRefusedOrGrowsByNoMoreThanATurning(FileFormat format) throws IOException {
        byte[] whole = PhotoFixtures.asSent(format, TURNED);
        Random random = new Random(20311203);
        for (int round = 0; round < 3000; round++) {
            byte[] damaged = whole.clone();
            for (int change = 0; change <= round % 4; change++) {
                damaged[random.nextInt(damaged.length)] = (byte) random.nextInt(256);
            }
            try {
                assertThat(clean(format, damaged)).hasSizeLessThanOrEqualTo(damaged.length + 40);
            } catch (InputNotAcceptedException refused) {
                assertThat(refused).hasNoCause();
            }
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"JPEG", "PNG", "WEBP", "GIF"})
    void aBigPhoto_isNeverWholeInMemory(FileFormat format) throws IOException {
        Path sent = Files.write(folder.resolve("big"), PhotoFixtures.big(format, TEN_MIB));
        clean(format, PhotoFixtures.plain(format));
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();

        long before = threads.getCurrentThreadAllocatedBytes();
        PhotoCleaner.clean(format, sent, folder.resolve("bigClean"));
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        long removed = Files.size(sent) - Files.size(folder.resolve("bigClean"));
        assertThat(removed).isBetween((long) PhotoFixtures.NOTE.length(), 100L);
        assertThat(allocated).isLessThan(TEN_MIB / 10);
    }

    private void assertRefusedOrClean(FileFormat format, byte[] sent) throws IOException {
        try {
            assertThat(latin(clean(format, sent))).doesNotContain(PhotoFixtures.WORDS);
        } catch (InputNotAcceptedException refused) {
            assertThat(refused).hasNoCause();
        }
    }

    private byte[] clean(FileFormat format, byte[] photo) throws IOException {
        Path sent = Files.write(folder.resolve("sent"), photo);
        Path clean = folder.resolve("clean");
        Files.deleteIfExists(clean);
        PhotoCleaner.clean(format, sent, clean);
        return Files.readAllBytes(clean);
    }

    private static String latin(byte[] photo) {
        return new String(photo, StandardCharsets.ISO_8859_1);
    }

    private static List<int[]> pixels(byte[] photo) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(photo))) {
            ImageReader reader = ImageIO.getImageReaders(stream).next();
            reader.setInput(stream);
            List<int[]> frames = new ArrayList<>();
            for (int i = 0; i < reader.getNumImages(true); i++) {
                BufferedImage frame = reader.read(i);
                frames.add(frame.getRGB(0, 0, frame.getWidth(), frame.getHeight(), null, 0, frame.getWidth()));
            }
            reader.dispose();
            return frames;
        }
    }
}
