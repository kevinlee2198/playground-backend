package com.wilton.playground.notification.controller.dto;

/**
 * Statuses are carried as the league {@code SeasonStatus} constant names. They are Strings because
 * the notification module may not depend on league types; graphql-java serialises a String equal to
 * an enum value's name for the enum-typed GraphQL field.
 */
public class SeasonStatusChangedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long seasonId;
    private String previousStatus;
    private String newStatus;

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public String getPreviousStatus() {
        return previousStatus;
    }

    public void setPreviousStatus(String previousStatus) {
        this.previousStatus = previousStatus;
    }

    public String getNewStatus() {
        return newStatus;
    }

    public void setNewStatus(String newStatus) {
        this.newStatus = newStatus;
    }
}
