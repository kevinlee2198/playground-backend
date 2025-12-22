package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

public class GameSaveRequest {
    private Long id;
    private Instant startDate;
    private Instant endDate;
    private SportType sportType;
    private final Set<TeamSaveRequest> teamSaveRequests = new HashSet<>();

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

    public Set<TeamSaveRequest> getTeamSaveRequests() {
        return teamSaveRequests;
    }

    public void addTeamSaveRequest(TeamSaveRequest teamSaveRequest) {
        this.teamSaveRequests.add(teamSaveRequest);
    }

    public void addTeamRequests(Set<TeamSaveRequest> teamSaveRequests) {
        this.teamSaveRequests.addAll(teamSaveRequests);
    }
}
