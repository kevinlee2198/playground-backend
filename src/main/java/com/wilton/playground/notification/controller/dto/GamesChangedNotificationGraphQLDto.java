package com.wilton.playground.notification.controller.dto;

import java.util.List;

public class GamesChangedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long groupId;
    private List<Long> gameIds;
    private Long newSeriesId;

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public List<Long> getGameIds() {
        return gameIds;
    }

    public void setGameIds(List<Long> gameIds) {
        this.gameIds = gameIds;
    }

    public Long getNewSeriesId() {
        return newSeriesId;
    }

    public void setNewSeriesId(Long newSeriesId) {
        this.newSeriesId = newSeriesId;
    }
}
