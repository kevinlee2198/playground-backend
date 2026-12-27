package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

public enum SoccerFormat {
    FIVE_ON_FIVE(ParticipationType.TEAM, null),
    SEVEN_ON_SEVEN(ParticipationType.TEAM, null),
    ELEVEN_ON_ELEVEN(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    SoccerFormat(ParticipationType participationType, Integer maxTeamSize) {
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
