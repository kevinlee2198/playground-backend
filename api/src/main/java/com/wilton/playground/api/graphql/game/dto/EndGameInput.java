package com.wilton.playground.api.graphql.game.dto;

public class EndGameInput {
    private Long id;

    public EndGameInput() {
    }

    public EndGameInput(Long id) {
        this.id = id;
    }

    public Long id() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
