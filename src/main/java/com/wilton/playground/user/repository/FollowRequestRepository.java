package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.FollowRequest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowRequestRepository extends JpaRepository<FollowRequest, Long> {

    Optional<FollowRequest> findByRequesterIdAndTargetId(String requesterId, String targetId);

    boolean existsByRequesterIdAndTargetId(String requesterId, String targetId);

    Window<FollowRequest> findByTargetId(String targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequesterId(String requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
            String requesterId1, String targetId1, String requesterId2, String targetId2);

    List<FollowRequest> findByTargetId(String targetId);

    List<FollowRequest> findByRequesterIdAndTargetIdIn(String requesterId, Collection<String> targetIds);

    List<FollowRequest> findByTargetIdAndRequesterIdIn(String targetId, Collection<String> requesterIds);
}
