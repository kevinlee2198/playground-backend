package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InviteLinkRepository extends JpaRepository<InviteLink, Long> {

    Optional<InviteLink> findByToken(String token);

    List<InviteLink> findByOwnerTypeAndOwnerId(OwnerType ownerType, Long ownerId);

    @Modifying
    @Query("update InviteLink il set il.usesRemaining = il.usesRemaining - 1 "
            + "where il.id = :id "
            + "and il.revokedAt is null "
            + "and il.usesRemaining is not null "
            + "and il.usesRemaining > 0 "
            + "and (il.expiresAt is null or il.expiresAt > CURRENT_TIMESTAMP)")
    int decrementUsesRemaining(@Param("id") Long id);
}
