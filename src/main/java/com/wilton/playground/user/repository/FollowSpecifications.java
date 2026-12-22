package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.UserBlock;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

public final class FollowSpecifications {

    private FollowSpecifications() {}

    public static Specification<Follow> followersOf(Long userId, Long viewerId) {
        return listOf("following", userId, "follower", viewerId);
    }

    public static Specification<Follow> followingOf(Long userId, Long viewerId) {
        return listOf("follower", userId, "following", viewerId);
    }

    public static Specification<Follow> mutualFollowsOf(Long userId) {
        return (root, query, cb) -> {
            if (query.getResultType() == Follow.class) {
                root.fetch("following");
            }
            Subquery<Integer> followBack = query.subquery(Integer.class);
            Root<Follow> back = followBack.from(Follow.class);
            followBack
                    .select(cb.literal(1))
                    .where(
                            cb.equal(
                                    back.get("follower").get("id"),
                                    root.get("following").get("id")),
                            cb.equal(back.get("following").get("id"), userId));
            return cb.and(cb.equal(root.get("follower").get("id"), userId), cb.exists(followBack));
        };
    }

    private static Specification<Follow> listOf(String ownerSide, Long userId, String listedSide, Long viewerId) {
        return (root, query, cb) -> {
            Predicate owner = cb.equal(root.get(ownerSide).get("id"), userId);
            if (viewerId == null) {
                return owner;
            }
            Path<Long> listed = root.get(listedSide).get("id");
            return cb.and(
                    owner,
                    cb.not(blockExists(query, cb, "blocker", viewerId, "blocked", listed)),
                    cb.not(blockExists(query, cb, "blocked", viewerId, "blocker", listed)));
        };
    }

    private static Predicate blockExists(
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            String viewerRole,
            Long viewerId,
            String listedRole,
            Path<Long> listed) {
        Subquery<Integer> block = query.subquery(Integer.class);
        Root<UserBlock> row = block.from(UserBlock.class);
        block.select(cb.literal(1))
                .where(
                        cb.equal(row.get(viewerRole).get("id"), viewerId),
                        cb.equal(row.get(listedRole).get("id"), listed));
        return cb.exists(block);
    }
}
