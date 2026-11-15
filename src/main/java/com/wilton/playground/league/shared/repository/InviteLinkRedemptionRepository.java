package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.InviteLinkRedemption;
import com.wilton.playground.league.shared.domain.InviteLinkRedemptionId;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InviteLinkRedemptionRepository extends JpaRepository<InviteLinkRedemption, InviteLinkRedemptionId> {

    boolean existsByInviteLinkIdAndUserId(Long inviteLinkId, Long userId);

    /**
     * Records the user's redemption unless one exists: 1 when inserted, 0 when it already exists. A concurrent
     * insert for the same link and user waits for the other transaction, then returns 0 if that one commits.
     */
    @Modifying
    @Query(
            value = "INSERT INTO invite_link_redemption (invite_link_id, user_id, redeemed_at) "
                    + "VALUES (:inviteLinkId, :userId, :redeemedAt) "
                    + "ON CONFLICT (invite_link_id, user_id) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(
            @Param("inviteLinkId") Long inviteLinkId,
            @Param("userId") Long userId,
            @Param("redeemedAt") Instant redeemedAt);
}
