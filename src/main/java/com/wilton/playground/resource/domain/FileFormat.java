package com.wilton.playground.resource.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

public enum FileFormat {
    JPEG("image/jpeg", "jpg", Category.IMAGE),
    PNG("image/png", "png", Category.IMAGE),
    WEBP("image/webp", "webp", Category.IMAGE),
    GIF("image/gif", "gif", Category.IMAGE),
    MP4("video/mp4", "mp4", Category.VIDEO),
    QUICKTIME("video/quicktime", "mov", Category.VIDEO),
    WEBM("video/webm", "webm", Category.VIDEO);

    public enum Category {
        IMAGE,
        VIDEO
    }

    private final String mimeType;
    private final String extension;
    private final Category category;

    FileFormat(String mimeType, String extension, Category category) {
        this.mimeType = mimeType;
        this.extension = extension;
        this.category = category;
    }

    public String mimeType() {
        return mimeType;
    }

    public String extension() {
        return extension;
    }

    public Category category() {
        return category;
    }

    /** What a stored file is called when somebody saves it. The name it had on the uploader's device is never known. */
    public String filename() {
        return switch (category) {
            case IMAGE -> "photo." + extension;
            case VIDEO -> "video." + extension;
        };
    }

    /**
     * Matches a declared MIME type case-insensitively, ignoring parameters and surrounding whitespace, and accepts
     * the aliases {@code image/jpg} (JPEG) and {@code video/x-m4v} (MP4). Aliases are safe because the PUT's
     * Content-Type comes from uploadHeaders, which always carry the canonical type.
     */
    public static Optional<FileFormat> fromMime(String mimeType) {
        if (mimeType == null) {
            return Optional.empty();
        }
        String normalized = mimeType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "image/jpg" -> Optional.of(JPEG);
            case "video/x-m4v" -> Optional.of(MP4);
            default ->
                Arrays.stream(values())
                        .filter(format -> format.mimeType.equals(normalized))
                        .findFirst();
        };
    }
}
