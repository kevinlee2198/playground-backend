package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.Organization;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface OrganizationRepository extends JpaRepository<Organization, Long> {

    Optional<Organization> findBySlug(String slug);

    boolean existsBySlug(String slug);

    Optional<Organization> findByCreatedByUserIdAndRequestId(Long createdByUserId, UUID requestId);

    Window<Organization> findByArchivedAtIsNull(ScrollPosition position, Limit limit, Sort sort);

    Window<Organization> findByArchivedAtIsNullAndNameContainingIgnoreCase(
            String nameFragment, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Share-locks the organization row until the caller's transaction ends and returns whether it
     * is archived, read from the locked row (empty when there is no such organization). Native and
     * scalar so the answer never comes from an entity loaded before the lock. The share lock conflicts
     * with the row lock an archive takes but not with other adds, so an archive and an add cannot both pass.
     * {@code MANDATORY}: a call outside a transaction would release the lock immediately.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select archived_at is not null from organization where id = :id for share", nativeQuery = true)
    Optional<Boolean> lockArchivedForShare(@Param("id") Long id);
}
