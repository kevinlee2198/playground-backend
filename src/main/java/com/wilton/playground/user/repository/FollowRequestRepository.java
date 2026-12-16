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
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface FollowRequestRepository extends JpaRepository<FollowRequest, Long> {

    String CHUNK = "select id, requester_id as \"requesterId\" from follow_request where target_id = :targetId"
            + " order by created_date, id limit :size";

    Optional<FollowRequest> findByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    @Query("select r.requester.id as requesterId, r.target.id as targetId from FollowRequest r where r.id = :id")
    Optional<FollowRequestPairRow> findPairById(@Param("id") Long id);

    boolean existsByRequester_IdAndTarget_Id(Long requesterId, Long targetId);

    Window<FollowRequest> findByTarget_Id(Long targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequester_Id(Long requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequester_IdAndTarget_IdOrRequester_IdAndTarget_Id(
            Long requesterId1, Long targetId1, Long requesterId2, Long targetId2);

    List<FollowRequest> findByRequester_IdAndTarget_IdIn(Long requesterId, Collection<Long> targetIds);

    List<FollowRequest> findByTarget_IdAndRequester_IdIn(Long targetId, Collection<Long> requesterIds);

    @Modifying
    @Query("delete from FollowRequest r where r.id = :id and r.target.id = :targetId")
    int deleteForTarget(@Param("id") Long id, @Param("targetId") Long targetId);

    @Modifying
    @Query("delete from FollowRequest r where r.id = :id and r.requester.id = :requesterId")
    int deleteForRequester(@Param("id") Long id, @Param("requesterId") Long requesterId);

    @Query(value = CHUNK, nativeQuery = true)
    List<PendingFollowRequestRow> findChunk(@Param("targetId") Long targetId, @Param("size") int size);

    @Query(
            value = "select distinct r.target_id from follow_request r"
                    + " join user_preferences p on p.user_id = r.target_id"
                    + " where p.profile_visibility = 'PUBLIC' order by r.target_id",
            nativeQuery = true)
    List<Long> findPublicTargetsWithPendingRequests();

    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "delete from follow_request where target_id = :targetId and id = any(:ids) returning requester_id",
            nativeQuery = true)
    List<Long> claimChunk(@Param("targetId") Long targetId, @Param("ids") Long[] ids);
}
