package com.wilton.playground.league.shared.api;

/**
 * Read-only lookup used by the notification module to resolve a League's chat room id without
 * depending on the competition package directly. Consumed by {@code LeagueChatRoomSyncListener}
 * (lands in PR 11). The real implementation is wired by {@code LeagueService} in PR 5.
 */
public interface LeagueChatRoomLookup {

    /** Returns the chat room id associated with the given league. */
    Long getChatRoomId(long leagueId);
}
