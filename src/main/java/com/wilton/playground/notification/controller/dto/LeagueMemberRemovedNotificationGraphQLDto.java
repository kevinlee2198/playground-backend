package com.wilton.playground.notification.controller.dto;

public class LeagueMemberRemovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long leagueId;
    /** Null when the membership change had no human actor. */
    private Long actorId;

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }
}
