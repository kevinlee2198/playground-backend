package com.wilton.playground.league.exception;

public class TeamScoreException extends RuntimeException {

    private final ScoreErrorCode code;
    private final Long teamInstanceId;

    public TeamScoreException(ScoreErrorCode code, Long teamInstanceId) {
        super("A team's score cannot be used");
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
