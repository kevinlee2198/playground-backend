package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;
import java.util.Optional;

public enum BasketballFormat {
    FIVE_ON_FIVE(ParticipationType.TEAM, null),
    THREE_ON_THREE(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    BasketballFormat(ParticipationType participationType, Integer maxTeamSize) {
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
