package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserBlock;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
