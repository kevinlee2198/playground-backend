package com.wilton.playground.notification.controller.dto;

import java.time.LocalDate;
import java.util.List;

public class GamesChangedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long groupId;
    private Long seasonId;
    private String change;
    private List<Long> gameIds;
    private LocalDate toDate;
    private String reason;
    private Long actorId;
    private Long newSeriesId;

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public String getChange() {
        return change;
    }

    public void setChange(String change) {
        this.change = change;
    }

    public List<Long> getGameIds() {
        return gameIds;
    }

    public void setGameIds(List<Long> gameIds) {
        this.gameIds = gameIds;
    }

    public LocalDate getToDate() {
        return toDate;
    }

    public void setToDate(LocalDate toDate) {
        this.toDate = toDate;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public Long getNewSeriesId() {
        return newSeriesId;
    }

    public void setNewSeriesId(Long newSeriesId) {
        this.newSeriesId = newSeriesId;
    }
}
