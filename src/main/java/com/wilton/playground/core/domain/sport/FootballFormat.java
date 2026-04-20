package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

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

    public Integer getMaxTeamSize() {
        return maxTeamSize;
    }
}
