package com.wilton.playground.notification.domain;

public enum NotificationTemplate {
    GAME_STARTED,
    NEW_FOLLOWER,
    GAME_INVITATION_RECEIVED,
    FOLLOW_REQUEST_RECEIVED,
    FOLLOW_REQUEST_APPROVED,

    // League / group notifications (requirements §8). Published by the league module's
    // LeagueNotificationFanoutListener; #12 and #13 land with their Quartz publishers in PR 12.
    INVITATION_RECEIVED,
    INVITATION_ACCEPTED,
    INVITATION_DECLINED,
    INVITE_LINK_REDEEMED,
    LEAGUE_MEMBER_ADDED,
    GROUP_MEMBER_ADDED,
    LEAGUE_MEMBER_REMOVED,
    GROUP_MEMBER_REMOVED,
    SEASON_STATUS_CHANGED,
    GAME_SCHEDULED,
    GAME_RESCHEDULED,
    GAME_CANCELLED,
    GAME_FORFEITED,
    RSVP_WAITLIST_PROMOTED,
    GAME_ISSUE_REPORTED,
    GAME_RESULT_REPORTED,
    GAME_RESULT_CONFIRMED
}
