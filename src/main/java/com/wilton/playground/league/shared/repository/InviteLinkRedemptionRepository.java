package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.InviteLinkRedemption;
import com.wilton.playground.league.shared.domain.InviteLinkRedemptionId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InviteLinkRedemptionRepository extends JpaRepository<InviteLinkRedemption, InviteLinkRedemptionId> {

    boolean existsByInviteLinkIdAndUserId(Long inviteLinkId, Long userId);
}
