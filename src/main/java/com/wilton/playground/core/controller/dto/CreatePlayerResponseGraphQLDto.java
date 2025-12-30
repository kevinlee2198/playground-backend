package com.wilton.playground.core.controller.dto;

public class CreatePlayerResponseGraphQLDto {
    private PlayerGraphQLDto player;

    public PlayerGraphQLDto getPlayer() {
        return player;
    }

    public void setPlayer(PlayerGraphQLDto player) {
        this.player = player;
    }
}
