package com.wilton.playground.notification.controller.dto;

public class GameResultDisputedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long disputedById;
    private String note;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getDisputedById() {
        return disputedById;
    }

    public void setDisputedById(Long disputedById) {
        this.disputedById = disputedById;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
