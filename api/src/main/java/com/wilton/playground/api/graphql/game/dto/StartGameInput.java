package com.wilton.playground.api.graphql.game.dto;

public class StartGameInput {
    private Long id;

    public StartGameInput() {
    }

    public StartGameInput(Long id) {
        this.id = id;
    }

    public Long id() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
