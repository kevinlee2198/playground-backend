package com.wilton.playground.resource.domain;

import java.util.UUID;

public final class ResourceKeyGenerator {
    private ResourceKeyGenerator() {}

    /** The key is built from server-side values only: no part of it comes from the client's filename. */
    public static String generateKey(UploadPurpose purpose, Long targetId, FileFormat format) {
        return purpose.keyPrefix() + "/" + targetId + "/" + UUID.randomUUID() + "." + format.extension();
    }
}
