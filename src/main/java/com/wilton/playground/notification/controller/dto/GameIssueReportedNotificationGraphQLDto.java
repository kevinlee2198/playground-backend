package com.wilton.playground.notification.controller.dto;

public class GameIssueReportedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long reporterId;
    private String concernType;
    private Long leagueTeamId;
    private String note;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getReporterId() {
        return reporterId;
    }

    public void setReporterId(Long reporterId) {
        this.reporterId = reporterId;
    }

    public String getConcernType() {
        return concernType;
    }

    public void setConcernType(String concernType) {
        this.concernType = concernType;
    }

    public Long getLeagueTeamId() {
        return leagueTeamId;
    }

    public void setLeagueTeamId(Long leagueTeamId) {
        this.leagueTeamId = leagueTeamId;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
