package com.wilton.playground.resource.domain;

import java.util.UUID;

public final class ResourceKeyGenerator {
    private ResourceKeyGenerator() {}

    public static String generateKey(UploadPurpose purpose, Long ownerId, String filename) {
        String uuid = UUID.randomUUID().toString();
        return purpose.keyPrefix() + "/" + ownerId + "/" + uuid + "_" + filename;
    }
}
