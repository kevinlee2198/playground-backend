package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FriendshipRepository extends JpaRepository<Friendship, String> {
    Optional<Friendship> findByRequesterIdAndAddresseeId(String requesterId, String addresseeId);

    Optional<Friendship> findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
            String requesterId1, String addresseeId1, String requesterId2, String addresseeId2);

    Window<Friendship> findByFriendshipStatusEqualsAndRequesterIdEqualsOrFriendshipStatusEqualsAndAddresseeIdEquals(
            FriendshipStatus status1,
            String requesterId,
            FriendshipStatus status2,
            String addresseeId,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<Friendship> findByRequesterIdAndAddresseeIdInOrAddresseeIdAndRequesterIdIn(
            String userId,
            Set<String> userIds,
            String userIdAgain,
            Set<String> userIdsAgain,
            ScrollPosition position,
            Limit limit,
            Sort sort);
}
