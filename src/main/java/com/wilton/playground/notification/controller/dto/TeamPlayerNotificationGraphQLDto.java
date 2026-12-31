package com.wilton.playground.notification.controller.dto;

public abstract class TeamPlayerNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long teamPlayerId;
    private Long actorId;

    public Long getTeamPlayerId() {
        return teamPlayerId;
    }

    public void setTeamPlayerId(Long teamPlayerId) {
        this.teamPlayerId = teamPlayerId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }
}
