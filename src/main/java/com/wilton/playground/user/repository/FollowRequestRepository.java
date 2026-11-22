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

    Optional<FollowRequest> findByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    boolean existsByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    Window<FollowRequest> findByTarget_Id(Long targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequester_Id(Long requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequester_IdAndTarget_IdOrRequester_IdAndTarget_Id(
            Long requesterId1, Long targetId1, Long requesterId2, Long targetId2);

    List<FollowRequest> findByTarget_Id(Long targetId);

    List<FollowRequest> findByRequester_IdAndTarget_IdIn(Long requesterId, Collection<Long> targetIds);

    List<FollowRequest> findByTarget_IdAndRequester_IdIn(Long targetId, Collection<Long> requesterIds);
}
