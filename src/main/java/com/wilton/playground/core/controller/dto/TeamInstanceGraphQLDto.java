package com.wilton.playground.core.controller.dto;

public class TeamInstanceGraphQLDto implements GameParticipantGraphQLDto {
    private Long id;
    private String name;
    private String description;
    private com.wilton.playground.common.core.SportType sportType;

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

    public com.wilton.playground.common.core.SportType getSportType() {
        return sportType;
    }

    public void setSportType(com.wilton.playground.common.core.SportType sportType) {
        this.sportType = sportType;
    }
}
