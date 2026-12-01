package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserBlock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    Optional<UserBlock> findByBlocker_IdAndBlocked_Id(Long blockerId, Long blockedId);

    // Check if either user has blocked the other
    boolean existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(
            Long blockerId1, Long blockedId1, Long blockerId2, Long blockedId2);

    // For blockedUsers query: users the caller has blocked (paginated)
    Window<UserBlock> findByBlocker_Id(Long blockerId, ScrollPosition position, Limit limit, Sort sort);

    // For BlockedUserContext: all blocks involving a user (both directions)
    Window<UserBlock> findByBlocker_IdOrBlocked_Id(
            Long blockerId, Long blockedId, ScrollPosition position, Limit limit, Sort sort);

    /**
     * The blocks between any id in users and any id in others, in either direction, as id pairs (no entity loaded).
     * Both OR branches are equality lists on user_block_blocker_blocked_ux (blocker_id, blocked_id).
     * Callers pass non-empty collections.
     */
    @Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from UserBlock b"
            + " where (b.blocker.id in :users and b.blocked.id in :others)"
            + " or (b.blocker.id in :others and b.blocked.id in :users)")
    List<UserBlockPairRow> findPairsBetween(
            @Param("users") Collection<Long> users, @Param("others") Collection<Long> others);
}
