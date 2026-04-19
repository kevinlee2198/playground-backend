package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvitationRepository extends JpaRepository<Invitation, Long> {

    Optional<Invitation> findByTokenAndStatus(String token, InvitationStatus status);

    Optional<Invitation> findByOwnerTypeAndOwnerIdAndEmailAndStatus(
            OwnerType ownerType, Long ownerId, String email, InvitationStatus status);

    Optional<Invitation> findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
            OwnerType ownerType, Long ownerId, Long inviteeUserId, InvitationStatus status);

    List<Invitation> findByStatusAndExpiresAtBefore(InvitationStatus status, Instant before);
}
