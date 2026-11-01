package com.wilton.playground.resource.domain;

import java.util.Arrays;
import java.util.Optional;

/** The closed set of file formats an upload may declare. */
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

    /** Exact match on the canonical MIME type: no case folding, parameters or aliases. */
    public static Optional<FileFormat> fromMime(String mimeType) {
        return Arrays.stream(values())
                .filter(format -> format.mimeType.equals(mimeType))
                .findFirst();
    }
}
