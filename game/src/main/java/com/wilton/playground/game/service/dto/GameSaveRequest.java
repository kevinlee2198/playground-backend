package com.wilton.playground.game.service.dto;

import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

public class GameSaveRequest {
    private Long id;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private final Set<TeamInstanceSaveRequest> teamInstanceSaveRequests = new HashSet<>();

    public GameSaveRequest() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public void setEndDate(Instant endDate) {
        this.endDate = endDate;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public Set<TeamInstanceSaveRequest> getTeamInstanceSaveRequests() {
        return teamInstanceSaveRequests;
    }

    public void addTeamInstanceSaveRequest(TeamInstanceSaveRequest teamInstanceSaveRequest) {
        this.teamInstanceSaveRequests.add(teamInstanceSaveRequest);
    }

    public void addTeamInstanceSaveRequests(Set<TeamInstanceSaveRequest> teamInstanceSaveRequests) {
        this.teamInstanceSaveRequests.addAll(teamInstanceSaveRequests);
    }
}
