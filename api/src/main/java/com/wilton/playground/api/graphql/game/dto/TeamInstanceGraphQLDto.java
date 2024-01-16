package com.wilton.playground.api.graphql.game.dto;

import java.util.List;

public class TeamInstanceGraphQLDto {
    private Long id;
    private String name;
    private String description;
    private List<PlayerGraphQLDto> players;

    public TeamInstanceGraphQLDto() {
    }

    public TeamInstanceGraphQLDto(Long id, String name, String description, List<PlayerGraphQLDto> players) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.players = players;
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

    public List<PlayerGraphQLDto> getPlayers() {
        return players;
    }

    public void setPlayers(List<PlayerGraphQLDto> players) {
        this.players = players;
    }
}
