package com.wilton.playground.notification.controller.dto;

public class LeagueMemberRemovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long leagueId;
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
