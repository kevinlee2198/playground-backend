package com.wilton.playground.common.exception;

public class TeamInstanceNotFoundException extends RuntimeException {

    private final Long teamInstanceId;

    public TeamInstanceNotFoundException(Long teamInstanceId) {
        super("TeamInstance " + teamInstanceId + " not found");
        this.teamInstanceId = teamInstanceId;
    }

    public TeamInstanceNotFoundException(Long teamInstanceId, String message) {
        super(message);
        this.teamInstanceId = teamInstanceId;
    }

    public Long getTeamInstanceId() {
        return teamInstanceId;
    }
}
