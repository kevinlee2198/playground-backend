package com.wilton.playground.resource.domain;

import java.util.UUID;

public final class ResourceKeyGenerator {
    private ResourceKeyGenerator() {}

    public static String generateKey(UploadPurpose purpose, Long targetId, FileFormat format) {
        return purpose.keyPrefix() + "/" + targetId + "/" + UUID.randomUUID() + "." + format.extension();
    }

    public static String generateOriginalVideoKey(UploadPurpose purpose, Long targetId, FileFormat format) {
        return "videos/original/" + generateKey(purpose, targetId, format);
    }
}
