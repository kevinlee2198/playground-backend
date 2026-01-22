package com.wilton.playground.core.domain;

import java.util.Set;

public sealed interface GameParticipant permits TeamInstance, IndividualParticipant {
    Long getId();

    Game getGame();

    Set<Player> getPlayers();
}
