package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public enum VolleyballFormat {
    INDOOR(ParticipationType.TEAM, null),
    BEACH(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    VolleyballFormat(ParticipationType participationType, Integer maxTeamSize) {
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
