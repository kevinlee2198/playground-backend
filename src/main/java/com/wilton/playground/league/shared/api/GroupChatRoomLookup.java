package com.wilton.playground.league.shared.api;

/**
 * Read-only lookup used by the notification module to resolve a Group's chat room id without
 * depending on the casual package directly. Consumed by {@code LeagueChatRoomSyncListener} (lands
 * in PR 11). The real implementation is wired by {@code GroupService} in PR 8.
 */
public interface GroupChatRoomLookup {

    /** Returns the chat room id associated with the given group. */
    Long getChatRoomId(long groupId);
}
