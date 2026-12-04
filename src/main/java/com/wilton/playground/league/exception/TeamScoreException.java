package com.wilton.playground.league.exception;

public class TeamScoreException extends RuntimeException {

    private final ScoreErrorCode code;
    private final Long teamInstanceId;

    public TeamScoreException(ScoreErrorCode code, Long teamInstanceId, String message) {
        super(message);
        this.code = code;
        this.teamInstanceId = teamInstanceId;
    }

    public ScoreErrorCode getCode() {
        return code;
    }

    public Long getTeamInstanceId() {
        return teamInstanceId;
    }
}
