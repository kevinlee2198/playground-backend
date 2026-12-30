package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public final class CommunitySpecifications {

    private CommunitySpecifications() {}

    /** @param role only where the account is in with this role, or null for any */
    public static <C extends Community> Specification<C> withMember(Long userId, MembershipRole role) {
        return (root, query, cb) -> {
            Subquery<Long> memberships = query.subquery(Long.class);
            Root<Membership> membership = memberships.from(Membership.class);
            List<Predicate> active = new ArrayList<>(List.of(
                    cb.equal(membership.get("communityId"), root.get("id")),
                    cb.equal(membership.get("person").get("userId"), userId),
                    cb.isNull(membership.get("endedAt"))));
            if (role != null) {
                active.add(cb.equal(membership.get("role"), role));
            }
            memberships.select(membership.get("id")).where(active);
            return cb.exists(memberships);
        };
    }
}
