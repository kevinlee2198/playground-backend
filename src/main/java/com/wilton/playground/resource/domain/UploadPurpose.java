package com.wilton.playground.resource.domain;

import java.util.EnumSet;
import java.util.Set;

public enum UploadPurpose {
    USER_PROFILE_PICTURE("user", FileFormats.STILL_IMAGES, 5 * Limits.MIB, 0, true, true),
    GAME_MEDIA("game", FileFormats.ALL, 10 * Limits.MIB, 100 * Limits.MIB, false, false),
    CHAT_MEDIA("chat", FileFormats.ALL, 10 * Limits.MIB, 100 * Limits.MIB, false, false),
    LEAGUE_LOGO("league", FileFormats.STILL_IMAGES, 2 * Limits.MIB, 0, true, true),
    GROUP_LOGO("group", FileFormats.STILL_IMAGES, 2 * Limits.MIB, 0, true, true),
    ORGANIZATION_LOGO("organization", FileFormats.STILL_IMAGES, 2 * Limits.MIB, 0, true, true);

    private final String keyPrefix;
    private final Set<FileFormat> formats;
    private final long maxImageBytes;
    private final long maxVideoBytes;
    private final boolean confirmedGenerically;
    private final boolean single;

    UploadPurpose(
            String keyPrefix,
            Set<FileFormat> formats,
            long maxImageBytes,
            long maxVideoBytes,
            boolean confirmedGenerically,
            boolean single) {
        this.keyPrefix = keyPrefix;
        this.formats = formats;
        this.maxImageBytes = maxImageBytes;
        this.maxVideoBytes = maxVideoBytes;
        this.confirmedGenerically = confirmedGenerically;
        this.single = single;
    }

    public String keyPrefix() {
        return keyPrefix;
    }

    public boolean allows(FileFormat format) {
        return formats.contains(format);
    }

    public long maxBytes(FileFormat format) {
        return format.category() == FileFormat.Category.VIDEO ? maxVideoBytes : maxImageBytes;
    }

    public boolean confirmedGenerically() {
        return confirmedGenerically;
    }

    public boolean single() {
        return single;
    }

    public String slotKey(Long ownerEntityId) {
        return name() + ":" + ownerEntityId;
    }

    private static final class Limits {
        static final long MIB = 1024L * 1024;
    }

    private static final class FileFormats {
        static final Set<FileFormat> STILL_IMAGES = EnumSet.of(FileFormat.JPEG, FileFormat.PNG, FileFormat.WEBP);
        static final Set<FileFormat> ALL = EnumSet.allOf(FileFormat.class);
    }
}
