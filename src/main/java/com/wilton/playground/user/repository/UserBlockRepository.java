package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserBlock;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    Optional<UserBlock> findByBlockerIdAndBlockedId(String blockerId, String blockedId);

    boolean existsByBlockerIdAndBlockedId(String blockerId, String blockedId);

    // Check if either user has blocked the other
    boolean existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
            String blockerId1, String blockedId1, String blockerId2, String blockedId2);

    // For blockedUsers query: users the caller has blocked (paginated)
    Window<UserBlock> findByBlockerId(String blockerId, ScrollPosition position, Limit limit, Sort sort);

    // For BlockedUserContext: all blocks involving a user (both directions)
    Window<UserBlock> findByBlockerIdOrBlockedId(
            String blockerId, String blockedId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByBlockerIdAndBlockedId(String blockerId, String blockedId);
}
