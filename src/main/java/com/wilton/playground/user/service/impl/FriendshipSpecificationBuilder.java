package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.controller.dto.FriendshipDirection;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public class FriendshipSpecificationBuilder {

    public static Specification<Friendship> withFilter(FriendshipFilterInput filter, String principalId) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Filter by status if provided
            FriendshipStatus status = filter != null ? filter.status() : null;
            if (status != null) {
                predicates.add(cb.equal(root.get("friendshipStatus"), status));
            } else {
                // Exclude BLOCKED by default — only show when explicitly requested
                predicates.add(cb.notEqual(root.get("friendshipStatus"), FriendshipStatus.BLOCKED));
            }

            // Filter by direction relative to current user
            FriendshipDirection direction = filter != null ? filter.direction() : null;
            if (direction != null) {
                if (direction == FriendshipDirection.INCOMING) {
                    // INCOMING = requests sent TO the current user (user is the addressee)
                    predicates.add(cb.equal(root.get("addressee").get("id"), principalId));
                } else if (direction == FriendshipDirection.OUTGOING) {
                    // OUTGOING = requests sent BY the current user (user is the requester)
                    predicates.add(cb.equal(root.get("requester").get("id"), principalId));
                }
            } else {
                // If no direction specified, return both directions (user is either requester or addressee)
                Predicate isRequester = cb.equal(root.get("requester").get("id"), principalId);
                Predicate isAddressee = cb.equal(root.get("addressee").get("id"), principalId);
                predicates.add(cb.or(isRequester, isAddressee));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
