package com.wilton.playground.league.shared.api;

/**
 * Read-only lookup that resolves a Group's chat room id without depending on the casual package
 * directly. Consumed by {@code LeagueChatRoomSyncListener}; implemented by {@code GroupService}.
 */
public interface GroupChatRoomLookup {

    /** Returns the chat room id associated with the given group. */
    Long getChatRoomId(long groupId);
}
