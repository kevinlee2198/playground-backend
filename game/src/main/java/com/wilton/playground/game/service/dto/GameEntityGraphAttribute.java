package com.wilton.playground.game.service.dto;

import com.wilton.playground.domain.EntityGraphAttribute;

public enum GameEntityGraphAttribute implements EntityGraphAttribute {
    TEAM_INSTANCES(new String[]{"teamInstances"}),
    PLAYERS(new String[]{"teamInstances", "players"}),
    LIVESTREAMS(new String[]{"livestreams"});

    private final String[] path;

    GameEntityGraphAttribute(String[] path) {
        this.path = path;
    }

    @Override
    public String[] path() {
        return path;
    }
}
