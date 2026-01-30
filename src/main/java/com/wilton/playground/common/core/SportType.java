package com.wilton.playground.common.core;

import java.util.Set;

public enum SportType {
    BASEBALL(),
    BASKETBALL(SportSubtype.FIVE_ON_FIVE, SportSubtype.THREE_ON_THREE),
    FOOTBALL(SportSubtype.FLAG_FOOTBALL, SportSubtype.AMERICAN_FOOTBALL),
    TENNIS(SportSubtype.SINGLES, SportSubtype.DOUBLES),
    PICKLEBALL(SportSubtype.SINGLES, SportSubtype.DOUBLES),
    SOFTBALL,
    SWIM;

    private final Set<SportSubtype> subtypes;

    SportType(SportSubtype... subtypes) {
        this.subtypes = Set.of(subtypes);
    }

    public Set<SportSubtype> getSubtypes() {
        return subtypes;
    }

    public enum SportSubtype {
        FIVE_ON_FIVE(ParticipationType.TEAM, 100),
        THREE_ON_THREE(ParticipationType.TEAM, 100),
        FLAG_FOOTBALL(ParticipationType.TEAM, 100),
        AMERICAN_FOOTBALL(ParticipationType.TEAM, 100),
        SINGLES(ParticipationType.INDIVIDUAL, 1),
        DOUBLES(ParticipationType.TEAM, 2);

        private final ParticipationType participationType;
        private final int maxTeamSize;

        SportSubtype(ParticipationType participationType, int maxTeamSize) {
            this.participationType = participationType;
            this.maxTeamSize = maxTeamSize;
        }

        public ParticipationType getParticipationType() {
            return participationType;
        }

        public int getMaxTeamSize() {
            return maxTeamSize;
        }
    }

    public enum ParticipationType {
        TEAM,
        INDIVIDUAL
    }
}
