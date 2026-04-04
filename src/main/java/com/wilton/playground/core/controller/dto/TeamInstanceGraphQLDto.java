package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.SportType;

public class TeamInstanceGraphQLDto implements GameParticipantGraphQLDto {
    private Long id;
    private String name;
    private String description;
    private SportType sportType;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }
}
