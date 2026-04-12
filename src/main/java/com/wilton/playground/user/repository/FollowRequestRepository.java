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

    Optional<FollowRequest> findByRequesterIdAndTargetId(Long requesterId, Long targetId);

    boolean existsByRequesterIdAndTargetId(Long requesterId, Long targetId);

    Window<FollowRequest> findByTargetId(Long targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequesterId(Long requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
            Long requesterId1, Long targetId1, Long requesterId2, Long targetId2);

    List<FollowRequest> findByTargetId(Long targetId);

    List<FollowRequest> findByRequesterIdAndTargetIdIn(Long requesterId, Collection<Long> targetIds);

    List<FollowRequest> findByTargetIdAndRequesterIdIn(Long targetId, Collection<Long> requesterIds);
}
