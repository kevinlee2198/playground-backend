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
        FIVE_ON_FIVE(ParticipationType.TEAM),
        THREE_ON_THREE(ParticipationType.TEAM),
        FLAG_FOOTBALL(ParticipationType.TEAM),
        AMERICAN_FOOTBALL(ParticipationType.TEAM),
        SINGLES(ParticipationType.INDIVIDUAL),
        DOUBLES(ParticipationType.TEAM);

        private final ParticipationType participationType;

        SportSubtype(ParticipationType participationType) {
            this.participationType = participationType;
        }

        public ParticipationType getParticipationType() {
            return participationType;
        }
    }

    public enum ParticipationType {
        TEAM,
        INDIVIDUAL
    }
}
