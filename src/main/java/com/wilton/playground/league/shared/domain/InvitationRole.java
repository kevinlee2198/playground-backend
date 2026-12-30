package com.wilton.playground.league.shared.domain;

public enum InvitationRole {
    ADMIN,
    MEMBER;

    public MembershipRole membershipRole() {
        return switch (this) {
            case ADMIN -> MembershipRole.ADMIN;
            case MEMBER -> MembershipRole.MEMBER;
        };
    }
}
