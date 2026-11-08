package com.wilton.playground.resource.service.impl;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Header-only byte arrays for the sniff tests, built in code so no binary files are committed. */
public final class SniffFixtures {

    private SniffFixtures() {}

    public static byte[] png() {
        return concat(pngSignature(), chunk("IHDR", new byte[13]), chunk("IDAT", new byte[4]));
    }

    /** A PNG with an {@code acTL} animation-control chunk before {@code IDAT}. */
    public static byte[] apng() {
        return concat(
                pngSignature(), chunk("IHDR", new byte[13]), chunk("acTL", new byte[8]), chunk("IDAT", new byte[4]));
    }

    public static byte[] jpeg() {
        return concat(
                new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16},
                ascii("JFIF"),
                new byte[] {0, 1, 1, 0, 0, 1, 0, 1, 0, 0});
    }

    public static byte[] gif() {
        return concat(ascii("GIF89a"), new byte[] {1, 0, 1, 0, 0, 0, 0});
    }

    public static byte[] webp() {
        return concat(ascii("RIFF"), new byte[] {0x1A, 0, 0, 0}, ascii("WEBPVP8 "), new byte[] {0x0E, 0, 0, 0});
    }

    public static byte[] html() {
        return ascii("<!DOCTYPE html><html><head><title>x</title></head><body>hi</body></html>");
    }

    public static byte[] svg() {
        return ascii(
                "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"></svg>");
    }

    public static byte[] pdf() {
        return ascii("%PDF-1.7\n%âãÏÓ\n1 0 obj\n<<>>\nendobj\n");
    }

    /** An ISO base media {@code ftyp} box: size, "ftyp", major brand, minor version, compatible brands. */
    public static byte[] ftyp(String majorBrand, String... compatibleBrands) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(ascii(majorBrand));
        body.writeBytes(new byte[] {0, 0, 0, 0});
        for (String brand : compatibleBrands) {
            body.writeBytes(ascii(brand));
        }
        byte[] payload = body.toByteArray();
        return concat(intBe(payload.length + 8), ascii("ftyp"), payload);
    }

    /** An EBML header (Matroska family) declaring the given DocType, e.g. "webm" or "matroska". */
    public static byte[] ebml(String docType) {
        return ebmlHeader(
                element(new byte[] {0x42, (byte) 0x86}, new byte[] {1}), // EBMLVersion
                element(new byte[] {0x42, (byte) 0xF7}, new byte[] {1}), // EBMLReadVersion
                element(new byte[] {0x42, (byte) 0x82}, ascii(docType)), // DocType
                element(new byte[] {0x42, (byte) 0x87}, new byte[] {4}), // DocTypeVersion
                element(new byte[] {0x42, (byte) 0x85}, new byte[] {2})); // DocTypeReadVersion
    }

    /** An EBML header element wrapping the given child elements (total child size must be under 127 bytes). */
    public static byte[] ebmlHeader(byte[]... children) {
        byte[] body = concat(children);
        return concat(new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, (byte) (0x80 | body.length)}, body);
    }

    /** A single EBML element with a one-byte size (value under 127 bytes). */
    public static byte[] element(byte[] id, byte[] value) {
        return concat(id, new byte[] {(byte) (0x80 | value.length)}, value);
    }

    /** Legacy QuickTime whose first atom is {@code moov} at offset 4, with no {@code ftyp}. */
    public static byte[] quicktimeWithoutFtyp() {
        return concat(intBe(24), ascii("moov"), intBe(16), ascii("mvhd"), new byte[8]);
    }

    public static byte[] heic() {
        return ftyp("heic", "mif1", "heic");
    }

    private static byte[] pngSignature() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    }

    private static byte[] chunk(String type, byte[] data) {
        return concat(intBe(data.length), ascii(type), data, new byte[4]);
    }

    private static byte[] intBe(int value) {
        return new byte[] {(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value};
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
}
