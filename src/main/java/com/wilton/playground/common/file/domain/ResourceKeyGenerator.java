package com.wilton.playground.common.file.domain;

import java.util.UUID;

public final class ResourceKeyGenerator {
    private ResourceKeyGenerator() {}

    public static String generateKey(ResourceOwnerType ownerType, String ownerId, String filename) {
        String uuid = UUID.randomUUID().toString();
        return switch (ownerType) {
            case USER -> "user/" + ownerId + "/" + uuid + "_" + filename;
            case GAME -> "game/" + ownerId + "/" + uuid + "_" + filename;
            case CHAT_MESSAGE -> "chat/" + ownerId + "/" + uuid + "_" + filename;
        };
    }
}
