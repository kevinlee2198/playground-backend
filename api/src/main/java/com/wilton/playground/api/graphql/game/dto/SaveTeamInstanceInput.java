package com.wilton.playground.api.graphql.game.dto;

import java.util.Set;

// todo convert to record
public class SaveTeamInstanceInput {
    private Long id;
    private String name;
    private String description;
    private Set<Long> playerIds;

    public Long id() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String description() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Set<Long> playerIds() {
        return playerIds;
    }

    public void setPlayerIds(Set<Long> playerIds) {
        this.playerIds = playerIds;
    }
}
