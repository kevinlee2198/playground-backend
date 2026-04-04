package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;
import java.util.Optional;

public enum PickleballFormat {
    SINGLES(ParticipationType.INDIVIDUAL, null),
    DOUBLES(ParticipationType.TEAM, 2);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    PickleballFormat(ParticipationType participationType, Integer maxTeamSize) {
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
