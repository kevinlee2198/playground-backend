package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InviteLinkRepository extends JpaRepository<InviteLink, Long>, JpaSpecificationExecutor<InviteLink> {

    Optional<InviteLink> findByToken(String token);

    List<InviteLink> findByOwnerTypeAndOwnerId(OwnerType ownerType, Long ownerId);

    /**
     * The owner's links, keyset-scrolled. Unless {@code includeInactive}, only links still redeemable at {@code
     * now}: not revoked, not expired, and not exhausted ({@code usesRemaining} null means unlimited). A
     * Specification because a derived query cannot express the ORs and a string {@code @Query} cannot scroll.
     */
    default Window<InviteLink> scrollForOwner(
            OwnerType ownerType,
            Long ownerId,
            boolean includeInactive,
            Instant now,
            ScrollPosition position,
            Limit limit,
            Sort sort) {
        Specification<InviteLink> spec = (root, query, cb) -> {
            Predicate owner =
                    cb.and(cb.equal(root.get("ownerType"), ownerType), cb.equal(root.get("ownerId"), ownerId));
            if (includeInactive) {
                return owner;
            }
            return cb.and(
                    owner,
                    cb.isNull(root.get("revokedAt")),
                    cb.or(cb.isNull(root.get("expiresAt")), cb.greaterThan(root.<Instant>get("expiresAt"), now)),
                    cb.or(cb.isNull(root.get("usesRemaining")), cb.greaterThan(root.<Integer>get("usesRemaining"), 0)));
        };
        return findBy(spec, q -> q.sortBy(sort).limit(limit.max()).scroll(position));
    }

    @Modifying
    @Query("update InviteLink il set il.usesRemaining = il.usesRemaining - 1 "
            + "where il.id = :id "
            + "and il.revokedAt is null "
            + "and il.usesRemaining is not null "
            + "and il.usesRemaining > 0 "
            + "and (il.expiresAt is null or il.expiresAt > CURRENT_TIMESTAMP)")
    int decrementUsesRemaining(@Param("id") Long id);

    /**
     * The archive revoke: every link of the owner still redeemable at {@code now} (not revoked, not expired, not
     * exhausted) gets {@code revokedAt = now}. {@code revokedById} stays null, which marks an archive revoke (see
     * {@link InviteLink#getRevokedById()}). Bulk updates bypass auditing, so the audit columns are set here.
     * Called after the owner row is flushed.
     *
     * <p>Never clearAutomatically: archiveGroup's series cascade is still pending.
     */
    @Modifying
    @Query("update InviteLink l set l.revokedAt = :now, l.lastModifiedDate = :now, l.lastModifiedBy = :actorId "
            + "where l.ownerType = :ownerType and l.ownerId = :ownerId and l.revokedAt is null "
            + "and (l.expiresAt is null or l.expiresAt > :now) "
            + "and (l.usesRemaining is null or l.usesRemaining > 0)")
    int revokeActiveForOwner(
            @Param("ownerType") OwnerType ownerType,
            @Param("ownerId") Long ownerId,
            @Param("now") Instant now,
            @Param("actorId") Long actorId);
}
