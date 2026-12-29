package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.FileFormat;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

public final class PhotoFixtures {

    public static final String PLACE = "Invented Reef";
    public static final String CAMERA = "Inventacam";
    public static final String TIME = "2031:02:03 04:05:06";
    public static final String NOTE = "a note nobody should read";
    public static final String PREVIEW = "PREVIEWBYTES";

    public static final List<String> WORDS =
            List.of(PLACE, CAMERA, TIME, NOTE, PREVIEW, "GPSLatitude", "Exif\0\0MM\0*\0\0\0\10\0\6");

    private static final int SOI_AND_JFIF = 20;
    private static final int PNG_SIGNATURE_AND_HEADER = 33;
    private static final int PNG_END = 12;
    private static final int RIFF_HEADER = 12;
    private static final int GIF_TRAILER = 1;

    private static final byte[] TINY_WEBP =
            Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
    private static final byte[] TINY_LOSSLESS_WEBP =
            Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");

    private static final byte[] END_OF_JPEG = {(byte) 0xFF, (byte) 0xD9};
    private static final byte[] GIF_LOOP =
            concat(bytes(0x21, 0xFF, 11), ascii("NETSCAPE2.0"), bytes(3, 1, 5, 0), bytes(0));
    private static final byte[] GIF_FRAME_TIME = bytes(0x21, 0xF9, 4, 0, 10, 0, 0, 0);

    private PhotoFixtures() {}

    public static byte[] ofSize(FileFormat format, long size) {
        byte[] plain = plain(format);
        if (plain.length > size) {
            throw new IllegalArgumentException("The smallest photo has " + plain.length + " bytes");
        }
        return Arrays.copyOf(plain, (int) size);
    }

    public static byte[] plain(FileFormat format) {
        return switch (format) {
            case JPEG -> written("jpg");
            case PNG -> written("png");
            case GIF -> written("gif");
            case WEBP -> TINY_WEBP.clone();
            default -> throw new IllegalArgumentException("Not a photo: " + format);
        };
    }

    public static byte[] asSent(FileFormat format, int turning) {
        return asSent(format, turning, ByteOrder.BIG_ENDIAN);
    }

    static byte[] asSent(FileFormat format, int turning, ByteOrder order) {
        byte[] exif = exif(turning, order);
        byte[] plain = plain(format);
        return switch (format) {
            case JPEG ->
                concat(
                        jpegStart(plain, bytes(2, 2), ascii(PREVIEW)),
                        segment(0xE1, ascii("Exif\0\0"), exif),
                        segment(0xE1, ascii("http://ns.adobe.com/xap/1.0/\0"), xmp()),
                        segment(0xE2, ascii("ICC_PROFILE\0"), bytes(1, 1), colourProfile()),
                        segment(0xE2, ascii("MPF\0"), ascii(NOTE)),
                        segment(0xED, ascii("Photoshop 3.0\0"), iptc()),
                        segment(0xFE, ascii(NOTE)),
                        jpegPicture(plain),
                        bytes(0xFF, 0xD8),
                        segment(0xE1, ascii("Exif\0\0"), exif),
                        jpegPicture(plain));
            case PNG ->
                concat(
                        Arrays.copyOf(plain, PNG_SIGNATURE_AND_HEADER),
                        chunk("iCCP", ascii("icc\0\0"), deflated(colourProfile())),
                        chunk("eXIf", exif),
                        chunk("tEXt", ascii("Comment\0" + NOTE)),
                        chunk("iTXt", ascii("XML:com.adobe.xmp\0\0\0\0\0"), xmp()),
                        chunk("tIME", bytes(2031 >> 8, 2031, 2, 3, 4, 5, 6)),
                        chunk("prVw", ascii(PREVIEW)),
                        pngPicture(plain),
                        chunk("IEND"),
                        ascii(NOTE));
            case WEBP ->
                riff(
                        riffChunk("VP8X", bytes(0x2C, 0, 0, 0), new byte[6]),
                        riffChunk("ICCP", colourProfile()),
                        webpPicture(plain),
                        riffChunk("EXIF", exif),
                        riffChunk("XMP ", xmp()),
                        riffChunk("NOTE", ascii(NOTE)));
            case GIF ->
                concat(
                        gifStart(plain),
                        GIF_LOOP,
                        concat(bytes(0x21, 0xFE, NOTE.length()), ascii(NOTE), bytes(0)),
                        concat(bytes(0x21, 0x01, 12), new byte[12], bytes(NOTE.length()), ascii(NOTE), bytes(0)),
                        concat(bytes(0x21, 0xFF, 11), ascii("XMP DataXMP"), xmp(), gifXmpEnd()),
                        concat(
                                bytes(0x21, 0xFF, 11),
                                ascii("INVENTED1.0"),
                                bytes(5),
                                ascii(PLACE.substring(0, 5)),
                                bytes(0)),
                        GIF_FRAME_TIME,
                        gifPicture(plain),
                        GIF_FRAME_TIME,
                        gifPicture(plain),
                        bytes(0x3B),
                        ascii(NOTE));
            default -> throw new IllegalArgumentException("Not a photo: " + format);
        };
    }

    static byte[] cleaned(FileFormat format, int turning) {
        byte[] plain = plain(format);
        byte[] exif = turning == 1 ? null : turningAlone(turning);
        return switch (format) {
            case JPEG ->
                concat(
                        jpegStart(plain, bytes(0, 0)),
                        exif == null ? new byte[0] : segment(0xE1, ascii("Exif\0\0"), exif),
                        segment(0xE2, ascii("ICC_PROFILE\0"), bytes(1, 1), colourProfile()),
                        jpegPicture(plain));
            case PNG ->
                concat(
                        Arrays.copyOf(plain, PNG_SIGNATURE_AND_HEADER),
                        chunk("iCCP", ascii("icc\0\0"), deflated(colourProfile())),
                        exif == null ? new byte[0] : chunk("eXIf", exif),
                        pngPicture(plain),
                        chunk("IEND"));
            case WEBP ->
                riff(
                        riffChunk("VP8X", bytes(exif == null ? 0x20 : 0x28, 0, 0, 0), new byte[6]),
                        riffChunk("ICCP", colourProfile()),
                        webpPicture(plain),
                        exif == null ? new byte[0] : riffChunk("EXIF", exif));
            case GIF ->
                concat(
                        gifStart(plain),
                        GIF_LOOP,
                        GIF_FRAME_TIME,
                        gifPicture(plain),
                        GIF_FRAME_TIME,
                        gifPicture(plain),
                        bytes(0x3B));
            default -> throw new IllegalArgumentException("Not a photo: " + format);
        };
    }

    static byte[] animatedPng(byte[]... added) {
        byte[] plain = plain(FileFormat.PNG);
        byte[] picture = pngPicture(plain);
        byte[] frame = concat(bytes(0, 0, 0, 0, 0, 0, 0, 48, 0, 0, 0, 32), new byte[8], bytes(0, 1, 0, 10, 0, 0));
        byte[] secondFrame = frame.clone();
        secondFrame[3] = 1;
        return concat(
                Arrays.copyOf(plain, PNG_SIGNATURE_AND_HEADER),
                chunk("acTL", bytes(0, 0, 0, 2, 0, 0, 0, 0)),
                chunk("fcTL", frame),
                picture,
                concat(added),
                chunk("fcTL", secondFrame),
                chunk("fdAT", bytes(0, 0, 0, 2), Arrays.copyOfRange(picture, 8, picture.length - 4)),
                chunk("IEND"));
    }

    static byte[] animatedWebp(byte[]... addedToEachFrame) {
        byte[] picture = Arrays.copyOfRange(TINY_LOSSLESS_WEBP, RIFF_HEADER, TINY_LOSSLESS_WEBP.length);
        byte[] frame = riffChunk("ANMF", new byte[12], bytes(100, 0, 0, 0), picture, concat(addedToEachFrame));
        return riff(
                riffChunk("VP8X", bytes(0x02, 0, 0, 0), new byte[6]),
                riffChunk("ANIM", bytes(0xFF, 0xFF, 0xFF, 0xFF, 0, 0)),
                frame,
                frame);
    }

    static byte[] progressiveJpeg() {
        return written("jpg", true);
    }

    static byte[] jpegNote() {
        return segment(0xFE, ascii(NOTE));
    }

    static byte[] pngNote() {
        return chunk("tEXt", ascii("Comment\0" + NOTE));
    }

    static byte[] webpNote() {
        return riffChunk("NOTE", ascii(NOTE));
    }

    static byte[] big(FileFormat format, int size) {
        byte[] noise = new byte[size];
        for (int i = 0; i < size; i++) {
            noise[i] = (byte) (i * 31 % 251);
        }
        return switch (format) {
            case JPEG -> concat(bytes(0xFF, 0xD8), jpegNote(), segment(0xDA, new byte[10]), noise, END_OF_JPEG);
            case PNG ->
                concat(
                        Arrays.copyOf(plain(FileFormat.PNG), PNG_SIGNATURE_AND_HEADER),
                        pngNote(),
                        chunk("IDAT", noise),
                        chunk("IEND"));
            case WEBP -> riff(riffChunk("VP8 ", noise), webpNote());
            case GIF -> {
                ByteArrayOutputStream parts = new ByteArrayOutputStream(size + size / 200);
                for (int at = 0; at < size; at += 255) {
                    int length = Math.min(255, size - at);
                    parts.write(length);
                    parts.write(noise, at, length);
                }
                yield concat(
                        ascii("GIF89a"),
                        new byte[7],
                        concat(bytes(0x21, 0xFE, NOTE.length()), ascii(NOTE), bytes(0)),
                        bytes(0x2C),
                        new byte[9],
                        bytes(8),
                        parts.toByteArray(),
                        bytes(0, 0x3B));
            }
            default -> throw new IllegalArgumentException("Not a photo: " + format);
        };
    }

    static BufferedImage picture() {
        BufferedImage picture = new BufferedImage(48, 32, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < picture.getWidth(); x++) {
            for (int y = 0; y < picture.getHeight(); y++) {
                picture.setRGB(x, y, x < 16 && y < 8 ? 0xD02020 : x / 8 * 0x000A14 + y / 8 * 0x1E0000);
            }
        }
        return picture;
    }

    public static byte[] words() {
        return ascii(String.join(" ", WORDS));
    }

    public static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    static byte[] segment(int marker, byte[]... body) {
        byte[] data = concat(body);
        return concat(bytes(0xFF, marker, data.length + 2 >> 8, data.length + 2), data);
    }

    static byte[] chunk(String type, byte[]... body) {
        byte[] typeAndData = concat(ascii(type), concat(body));
        CRC32 checksum = new CRC32();
        checksum.update(typeAndData);
        return ByteBuffer.allocate(typeAndData.length + 8)
                .putInt(typeAndData.length - 4)
                .put(typeAndData)
                .putInt((int) checksum.getValue())
                .array();
    }

    static byte[] riffChunk(String type, byte[]... body) {
        byte[] data = concat(body);
        return ByteBuffer.allocate(8 + data.length + data.length % 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put(ascii(type))
                .putInt(data.length)
                .put(data)
                .array();
    }

    static byte[] riff(byte[]... chunks) {
        return riffChunk("RIFF", ascii("WEBP"), concat(chunks));
    }

    static byte[] colourProfile() {
        return ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
    }

    private static byte[] jpegStart(byte[] plain, byte[] previewSize, byte[]... preview) {
        byte[] beforeThePreview = Arrays.copyOfRange(plain, 6, SOI_AND_JFIF - 2);
        return concat(bytes(0xFF, 0xD8), segment(0xE0, beforeThePreview, previewSize, concat(preview)));
    }

    private static byte[] jpegPicture(byte[] plain) {
        return Arrays.copyOfRange(plain, SOI_AND_JFIF, plain.length);
    }

    private static byte[] pngPicture(byte[] plain) {
        return Arrays.copyOfRange(plain, PNG_SIGNATURE_AND_HEADER, plain.length - PNG_END);
    }

    private static byte[] webpPicture(byte[] plain) {
        return Arrays.copyOfRange(plain, RIFF_HEADER, plain.length);
    }

    private static byte[] gifStart(byte[] plain) {
        return Arrays.copyOf(plain, gifStartLength(plain));
    }

    private static byte[] gifPicture(byte[] plain) {
        return Arrays.copyOfRange(plain, gifStartLength(plain), plain.length - GIF_TRAILER);
    }

    private static int gifStartLength(byte[] plain) {
        boolean hasColours = (plain[10] & 0x80) != 0;
        return 13 + (hasColours ? 3 << (plain[10] & 7) + 1 : 0);
    }

    private static byte[] gifXmpEnd() {
        byte[] end = new byte[258];
        end[0] = 1;
        for (int i = 1; i <= 256; i++) {
            end[i] = (byte) (256 - i);
        }
        return end;
    }

    private static byte[] xmp() {
        return ascii("""
                <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                 xmlns:exif="http://ns.adobe.com/exif/1.0/" xmlns:tiff="http://ns.adobe.com/tiff/1.0/"
                 xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/" xmlns:dc="http://example.test/invented/"
                 exif:GPSLatitude="40,30.0S" exif:GPSLongitude="120,15.0W" exif:DateTimeOriginal="%s"
                 tiff:Make="%s" photoshop:City="%s"/>
                </rdf:RDF></x:xmpmeta><?xpacket end="w"?>""".formatted(TIME, CAMERA, PLACE));
    }

    private static byte[] iptc() {
        byte[] city = concat(bytes(0x1C, 2, 90, 0, PLACE.length()), ascii(PLACE));
        return concat(ascii("8BIM"), bytes(4, 4, 0, 0, 0, 0, 0, city.length), city);
    }

    private static byte[] deflated(byte[] data) {
        try (Deflater deflater = new Deflater()) {
            deflater.setInput(data);
            deflater.finish();
            byte[] buffer = new byte[data.length + 100];
            return Arrays.copyOf(buffer, deflater.deflate(buffer));
        }
    }

    private static byte[] written(String type) {
        return written(type, false);
    }

    private static byte[] written(String type, boolean progressive) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName(type).next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam how = writer.getDefaultWriteParam();
            if (progressive) {
                how.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            }
            writer.setOutput(stream);
            writer.write(null, new IIOImage(picture(), null, null), how);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static byte[] turningAlone(int turning) {
        return concat(
                ascii("MM\0*"), bytes(0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, turning, 0, 0), new byte[4]);
    }

    private static byte[] exif(int turning, ByteOrder order) {
        byte[] preview = ascii(PREVIEW);
        int first = 8;
        int second = first + main(turning, 0, 0, 0, order).length;
        int position = second + details(second, order).length;
        int previewDirectory = position + position(position, order).length;
        int previewAt = previewDirectory + previewDirectory(previewDirectory, 0, preview.length, order).length;
        return concat(
                order == ByteOrder.BIG_ENDIAN ? ascii("MM\0*") : ascii("II*\0"),
                number(first, order),
                main(turning, second, position, previewDirectory, order),
                details(second, order),
                position(position, order),
                previewDirectory(previewDirectory, previewAt, preview.length, order),
                preview);
    }

    private static byte[] main(int turning, int details, int position, int previewDirectory, ByteOrder order) {
        return directory(
                8,
                previewDirectory,
                order,
                text(0x010F, CAMERA),
                text(0x0110, CAMERA),
                shortValue(0x0112, turning, order),
                text(0x0132, TIME),
                longValue(0x8769, details, order),
                longValue(0x8825, position, order));
    }

    private static byte[] details(int at, ByteOrder order) {
        return directory(at, 0, order, text(0x9003, TIME), new Entry(0x927C, 7, NOTE.length(), ascii(NOTE)));
    }

    private static byte[] position(int at, ByteOrder order) {
        return directory(
                at, 0, order, text(1, "S"), degrees(2, 40, 30, order), text(3, "W"), degrees(4, 120, 15, order));
    }

    private static byte[] previewDirectory(int at, int previewAt, int length, ByteOrder order) {
        return directory(
                at,
                0,
                order,
                shortValue(0x0103, 6, order),
                longValue(0x0201, previewAt, order),
                longValue(0x0202, length, order));
    }

    private record Entry(int tag, int type, int count, byte[] value) {}

    private static Entry text(int tag, String text) {
        return new Entry(tag, 2, text.length() + 1, ascii(text + "\0"));
    }

    private static Entry shortValue(int tag, int value, ByteOrder order) {
        return new Entry(
                tag,
                3,
                1,
                ByteBuffer.allocate(4).order(order).putShort((short) value).array());
    }

    private static Entry longValue(int tag, int value, ByteOrder order) {
        return new Entry(tag, 4, 1, number(value, order));
    }

    private static Entry degrees(int tag, int degrees, int minutes, ByteOrder order) {
        ByteBuffer value = ByteBuffer.allocate(24).order(order);
        value.putInt(degrees).putInt(1).putInt(minutes).putInt(1).putInt(0).putInt(1);
        return new Entry(tag, 5, 3, value.array());
    }

    private static byte[] number(int value, ByteOrder order) {
        return ByteBuffer.allocate(4).order(order).putInt(value).array();
    }

    private static byte[] directory(int at, int next, ByteOrder order, Entry... entries) {
        int length = 2 + 12 * entries.length + 4;
        ByteArrayOutputStream values = new ByteArrayOutputStream();
        ByteBuffer directory = ByteBuffer.allocate(length).order(order).putShort((short) entries.length);
        for (Entry entry : entries) {
            directory
                    .putShort((short) entry.tag())
                    .putShort((short) entry.type())
                    .putInt(entry.count());
            if (entry.value().length <= 4) {
                directory.put(Arrays.copyOf(entry.value(), 4));
            } else {
                directory.putInt(at + length + values.size());
                values.writeBytes(entry.value());
            }
        }
        return concat(directory.putInt(next).array(), values.toByteArray());
    }
}
