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
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FriendshipRepository extends JpaRepository<Friendship, String>, JpaSpecificationExecutor<Friendship> {
    Optional<Friendship> findByRequesterIdAndAddresseeId(String requesterId, String addresseeId);

    Optional<Friendship> findByRequesterIdAndAddresseeIdAndFriendshipStatus(
            String requesterId, String addresseeId, FriendshipStatus friendshipStatus);

    Optional<Friendship> findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
            String requesterId1, String addresseeId1, String requesterId2, String addresseeId2);

    Window<Friendship> findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
            String requesterId,
            FriendshipStatus status1,
            String addresseeId,
            FriendshipStatus status2,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<Friendship>
            findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                    String requesterId,
                    Set<String> addresseeIds,
                    FriendshipStatus excludeStatus1,
                    String addresseeId,
                    Set<String> requesterIds,
                    FriendshipStatus excludeStatus2,
                    ScrollPosition position,
                    Limit limit,
                    Sort sort);
}
