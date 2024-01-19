package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.Set;

// todo - convert to record
public class SaveGameInput {
    private Long id;
    private Instant startDate;
    private SportType sportType;
    private Set<SaveTeamInstanceInput> teamInstances;

    public SaveGameInput() {
    }

    public SaveGameInput(Long id, Instant startDate, SportType sportType, Set<SaveTeamInstanceInput> teamInstances) {
        this.id = id;
        this.startDate = startDate;
        this.sportType = sportType;
        this.teamInstances = teamInstances;
    }

    public Long id() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant startDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public SportType sportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public Set<SaveTeamInstanceInput> teamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(Set<SaveTeamInstanceInput> teamInstances) {
        this.teamInstances = teamInstances;
    }
}
