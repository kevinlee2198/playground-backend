package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

public class GameResultGraphQLDto {

    private Long id;
    private Long reportedById;
    private Instant reportedAt;
    private Long confirmedById;
    private Instant confirmedAt;
    private Long forfeitWinnerTeamInstanceId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getReportedById() {
        return reportedById;
    }

    public void setReportedById(Long reportedById) {
        this.reportedById = reportedById;
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public void setReportedAt(Instant reportedAt) {
        this.reportedAt = reportedAt;
    }

    public Long getConfirmedById() {
        return confirmedById;
    }

    public void setConfirmedById(Long confirmedById) {
        this.confirmedById = confirmedById;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Long getForfeitWinnerTeamInstanceId() {
        return forfeitWinnerTeamInstanceId;
    }

    public void setForfeitWinnerTeamInstanceId(Long forfeitWinnerTeamInstanceId) {
        this.forfeitWinnerTeamInstanceId = forfeitWinnerTeamInstanceId;
    }
}
