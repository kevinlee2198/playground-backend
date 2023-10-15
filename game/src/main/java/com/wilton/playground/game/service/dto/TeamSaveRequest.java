package com.wilton.playground.game.service.dto;

import java.util.Set;

public class TeamSaveRequest {
    private Long id;
    private String name;
    private String description;
    private Set<Long> playerIds;

    public TeamSaveRequest() {
    }

    public TeamSaveRequest(Long id, String name, String description, Set<Long> playerIds) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.playerIds = playerIds;
    }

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

    public Set<Long> getPlayerIds() {
        return playerIds;
    }

    public void setPlayerIds(Set<Long> playerIds) {
        this.playerIds = playerIds;
    }
}
