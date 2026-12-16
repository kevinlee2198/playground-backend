package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.FollowRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface FollowRequestRepository extends JpaRepository<FollowRequest, Long> {

    String PENDING_FOR_TARGET = "select id, requester_id as \"requesterId\", created_date as \"createdDate\""
            + " from follow_request where target_id = :targetId";

    String OLDEST_FIRST = " order by created_date, id limit :size";

    String CHUNK_AFTER = PENDING_FOR_TARGET + " and (created_date, id) > (:afterCreatedDate, :afterId)" + OLDEST_FIRST;

    Optional<FollowRequest> findByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    boolean existsByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    Window<FollowRequest> findByTarget_Id(Long targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequester_Id(Long requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequester_IdAndTarget_IdOrRequester_IdAndTarget_Id(
            Long requesterId1, Long targetId1, Long requesterId2, Long targetId2);

    List<FollowRequest> findByTarget_Id(Long targetId);

    List<FollowRequest> findByRequester_IdAndTarget_IdIn(Long requesterId, Collection<Long> targetIds);

    List<FollowRequest> findByTarget_IdAndRequester_IdIn(Long targetId, Collection<Long> requesterIds);

    @Modifying
    @Query("delete from FollowRequest r where r.id = :id and r.target.id = :targetId")
    int deleteForTarget(@Param("id") Long id, @Param("targetId") Long targetId);

    @Modifying
    @Query("delete from FollowRequest r where r.id = :id and r.requester.id = :requesterId")
    int deleteForRequester(@Param("id") Long id, @Param("requesterId") Long requesterId);

    @Query(value = PENDING_FOR_TARGET + OLDEST_FIRST, nativeQuery = true)
    List<PendingFollowRequestRow> findChunk(@Param("targetId") Long targetId, @Param("size") int size);

    @Query(value = CHUNK_AFTER, nativeQuery = true)
    List<PendingFollowRequestRow> findChunkAfter(
            @Param("targetId") Long targetId,
            @Param("afterCreatedDate") Instant afterCreatedDate,
            @Param("afterId") Long afterId,
            @Param("size") int size);

    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "delete from follow_request where target_id = :targetId and id = any(:ids) returning requester_id",
            nativeQuery = true)
    List<Long> claimChunk(@Param("targetId") Long targetId, @Param("ids") Long[] ids);
}
