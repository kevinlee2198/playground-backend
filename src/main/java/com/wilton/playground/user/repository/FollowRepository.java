package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Follow;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FollowRepository extends JpaRepository<Follow, Long> {

    Optional<Follow> findByFollower_IdAndFollowing_Id(Long followerId, Long followingId);

    boolean existsByFollower_IdAndFollowing_Id(Long followerId, Long followingId);

    Window<Follow> findByFollowing_Id(Long followingId, ScrollPosition position, Limit limit, Sort sort);

    Window<Follow> findByFollower_Id(Long followerId, ScrollPosition position, Limit limit, Sort sort);

    long countByFollowing_Id(Long followingId);

    long countByFollower_Id(Long followerId);

    @Query("SELECT f.following.id, COUNT(f) FROM Follow f WHERE f.following.id IN :userIds GROUP BY f.following.id")
    List<Object[]> countFollowersByFollowingIdIn(@Param("userIds") Set<Long> userIds);

    @Query("SELECT f.follower.id, COUNT(f) FROM Follow f WHERE f.follower.id IN :userIds GROUP BY f.follower.id")
    List<Object[]> countFollowingByFollowerIdIn(@Param("userIds") Set<Long> userIds);

    void deleteByFollower_IdAndFollowing_IdOrFollower_IdAndFollowing_Id(
            Long followerId1, Long followingId1, Long followerId2, Long followingId2);

    @EntityGraph(attributePaths = {"follower", "following"})
    List<Follow> findByFollower_IdAndFollowing_IdIn(Long followerId, Set<Long> followingIds);

    List<Follow> findByFollowing_IdAndFollower_IdIn(Long followingId, Set<Long> followerIds);

    @Modifying
    @Query(
            value = "INSERT INTO follow (id, follower_id, following_id, created_date, last_modified_date) "
                    + "VALUES (nextval('follow_seq'), :followerId, :followingId, now(), now()) "
                    + "ON CONFLICT (follower_id, following_id) DO NOTHING",
            nativeQuery = true)
    int insertIgnoreDuplicate(@Param("followerId") Long followerId, @Param("followingId") Long followingId);
}
