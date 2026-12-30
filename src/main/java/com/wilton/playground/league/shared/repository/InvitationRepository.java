package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvitationRepository extends JpaRepository<Invitation, Long> {

    Optional<Invitation> findByCommunityIdAndInviteeUserIdAndStatus(
            Long communityId, Long inviteeUserId, InvitationStatus status);

    List<Invitation> findByCommunityIdAndInviteeUserIdInAndStatus(
            Long communityId, Collection<Long> inviteeUserIds, InvitationStatus status);

    List<Invitation> findByIdInAndStatus(Collection<Long> ids, InvitationStatus status);

    Window<Invitation> findByCommunityIdAndStatus(
            Long communityId, InvitationStatus status, ScrollPosition position, Limit limit, Sort sort);

    Window<Invitation> findByInviteeUserIdAndStatus(
            Long inviteeUserId, InvitationStatus status, ScrollPosition position, Limit limit, Sort sort);

    @Query("select i.communityId from Invitation i where i.id = :id")
    Optional<Long> findCommunityIdById(@Param("id") Long id);

    @Query("""
            select i.inviteeUserId from Invitation i
            where i.communityId = :communityId and i.inviteeUserId in :userIds
              and i.status = com.wilton.playground.league.shared.domain.InvitationStatus.DECLINED
              and not exists (
                select 1 from Membership m
                where m.communityId = i.communityId and m.person.userId = i.inviteeUserId
                  and m.joinedAt > i.answeredAt)""")
    Set<Long> findUserIdsWhoDeclinedAndNeverJoinedSince(
            @Param("communityId") Long communityId, @Param("userIds") Collection<Long> userIds);

    @Modifying
    @Query("""
            update Invitation i
            set i.status = com.wilton.playground.league.shared.domain.InvitationStatus.REVOKED,
              i.lastModifiedDate = :now, i.lastModifiedBy = :actorId
            where i.communityId = :communityId
              and i.status = com.wilton.playground.league.shared.domain.InvitationStatus.SENT""")
    void revokeOpen(@Param("communityId") Long communityId, @Param("now") Instant now, @Param("actorId") Long actorId);
}
