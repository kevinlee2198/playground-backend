package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public enum FootballFormat {
    FLAG_FOOTBALL(ParticipationType.TEAM, null),
    AMERICAN_FOOTBALL(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    FootballFormat(ParticipationType participationType, Integer maxTeamSize) {
        this.participationType = participationType;
        this.maxTeamSize = maxTeamSize;
    }

    public ParticipationType getParticipationType() {
        return participationType;
    }

    public Optional<Integer> getMaxTeamSize() {
        return Optional.ofNullable(maxTeamSize);
    }
}
