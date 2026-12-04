package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

public sealed interface GameMetadataEntity
        permits BasketballGameMetadata,
                TennisGameMetadata,
                FootballGameMetadata,
                PickleballGameMetadata,
                BaseballGameMetadata,
                VolleyballGameMetadata {

    Long getId();

    ParticipationType getParticipationType();

    Integer getMaxTeamSize();
}
