package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;

/**
 * Equality is identity, not the record's value equality: this DTO is a {@code @BatchMapping} key reachable from
 * {@code notificationEvents}, and two pushes of the same row on one subscription must not share a cached
 * {@code person}.
 */
public record MemberGraphQLDto(
        Long id,
        Long communityId,
        Long personId,
        Long userId,
        String typedName,
        MembershipRole role,
        Instant joinedAt) {

    public static MemberGraphQLDto of(Membership membership) {
        Person person = membership.getPerson();
        return new MemberGraphQLDto(
                membership.getId(),
                membership.getCommunityId(),
                person.getId(),
                person.getUserId(),
                person.getName(),
                membership.getRole(),
                membership.getJoinedAt());
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
