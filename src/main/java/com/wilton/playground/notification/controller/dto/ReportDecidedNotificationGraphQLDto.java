package com.wilton.playground.notification.controller.dto;

public class ReportDecidedNotificationGraphQLDto extends NotificationGraphQLDto {
    private boolean actionTaken;

    public boolean isActionTaken() {
        return actionTaken;
    }

    public void setActionTaken(boolean actionTaken) {
        this.actionTaken = actionTaken;
    }
}
