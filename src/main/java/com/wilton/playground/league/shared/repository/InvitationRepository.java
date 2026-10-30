package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvitationRepository extends JpaRepository<Invitation, Long> {

    Optional<Invitation> findByTokenAndStatus(String token, InvitationStatus status);

    /** Status-agnostic token lookup: the accept path decides authorization before revealing the status. */
    Optional<Invitation> findByToken(String token);

    Optional<Invitation> findByOwnerTypeAndOwnerIdAndEmailAndStatus(
            OwnerType ownerType, Long ownerId, String email, InvitationStatus status);

    Optional<Invitation> findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
            OwnerType ownerType, Long ownerId, Long inviteeUserId, InvitationStatus status);

    /**
     * The {@code SENT} listing: excludes rows past {@code expiresAt} that the hourly sweep has not yet moved to
     * {@code EXPIRED}, since they already read as expired.
     */
    Window<Invitation> findByOwnerTypeAndOwnerIdAndStatusAndExpiresAtAfter(
            OwnerType ownerType,
            Long ownerId,
            InvitationStatus status,
            Instant now,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<Invitation> findByOwnerTypeAndOwnerIdAndStatus(
            OwnerType ownerType,
            Long ownerId,
            InvitationStatus status,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<Invitation> findByOwnerTypeAndOwnerId(
            OwnerType ownerType, Long ownerId, ScrollPosition position, Limit limit, Sort sort);

    /**
     * The expiry sweep: {@code from} rows past {@code expiresAt} move to {@code to}, with
     * {@code lastEventAt} set to the moment they actually expired. Bulk updates bypass auditing, so
     * {@code lastModifiedDate} is set here. Called with {@code SENT → EXPIRED}.
     */
    @Modifying
    @Query("update Invitation i set i.status = :to, i.lastEventAt = i.expiresAt, i.lastModifiedDate = :now "
            + "where i.status = :from and i.expiresAt < :now")
    int expireOverdue(
            @Param("from") InvitationStatus from, @Param("to") InvitationStatus to, @Param("now") Instant now);
}
