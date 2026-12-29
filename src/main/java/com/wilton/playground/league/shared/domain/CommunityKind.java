package com.wilton.playground.league.shared.domain;

public enum CommunityKind {
    LEAGUE,
    GROUP,
    ORGANIZATION;

    public static CommunityKind of(OwnerType ownerType) {
        return switch (ownerType) {
            case LEAGUE -> LEAGUE;
            case GROUP -> GROUP;
        };
    }
}
