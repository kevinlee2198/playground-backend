package com.wilton.playground.notification.controller.dto;

public class LeagueArchivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long leagueId;
    private Long actorId;
    private int cancelledGameCount;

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

    public int getCancelledGameCount() {
        return cancelledGameCount;
    }

    public void setCancelledGameCount(int cancelledGameCount) {
        this.cancelledGameCount = cancelledGameCount;
    }
}
