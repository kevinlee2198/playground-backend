package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Follow;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FollowRepository extends JpaRepository<Follow, Long> {

    Optional<Follow> findByFollowerIdAndFollowingId(String followerId, String followingId);

    boolean existsByFollowerIdAndFollowingId(String followerId, String followingId);

    // Followers of a user (paginated)
    Window<Follow> findByFollowingId(String followingId, ScrollPosition position, Limit limit, Sort sort);

    // Users that a user follows (paginated)
    Window<Follow> findByFollowerId(String followerId, ScrollPosition position, Limit limit, Sort sort);

    long countByFollowingId(String followingId);

    long countByFollowerId(String followerId);

    // Batch count followers for multiple users — aggregation requires @Query
    @Query("SELECT f.following.id, COUNT(f) FROM Follow f WHERE f.following.id IN :userIds GROUP BY f.following.id")
    List<Object[]> countFollowersByFollowingIdIn(@Param("userIds") Set<String> userIds);

    // Batch count following for multiple users — aggregation requires @Query
    @Query("SELECT f.follower.id, COUNT(f) FROM Follow f WHERE f.follower.id IN :userIds GROUP BY f.follower.id")
    List<Object[]> countFollowingByFollowerIdIn(@Param("userIds") Set<String> userIds);

    void deleteByFollowerIdAndFollowingId(String followerId, String followingId);

    // Delete all follows involving a user pair (for block cleanup — both directions)
    void deleteByFollowerIdAndFollowingIdOrFollowerIdAndFollowingId(
            String followerId1, String followingId1, String followerId2, String followingId2);

    // Batch check: does the viewer follow these users?
    List<Follow> findByFollowerIdAndFollowingIdIn(String followerId, Set<String> followingIds);

    // Batch check: do these users follow the viewer?
    List<Follow> findByFollowingIdAndFollowerIdIn(String followingId, Set<String> followerIds);
}
