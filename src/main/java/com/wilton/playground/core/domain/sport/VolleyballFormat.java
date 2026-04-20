package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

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

    public Integer getMaxTeamSize() {
        return maxTeamSize;
    }
}
