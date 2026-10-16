package com.wilton.playground.league.shared.api;

/**
 * Read-only lookup that resolves a League's chat room id without depending on the competition
 * package directly. Consumed by {@code LeagueChatRoomSyncListener}; implemented by
 * {@code LeagueService}.
 */
public interface LeagueChatRoomLookup {

    /** Returns the chat room id associated with the given league. */
    Long getChatRoomId(long leagueId);
}
