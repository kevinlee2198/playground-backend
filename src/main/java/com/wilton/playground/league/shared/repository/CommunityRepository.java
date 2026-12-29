package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.Community;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface CommunityRepository extends JpaRepository<Community, Long> {

    Optional<Community> findByCreatedByUserIdAndRequestId(Long createdByUserId, UUID requestId);

    @Query("select c.id from Community c where c.id in :ids and c.archivedAt is not null")
    Set<Long> findArchivedIds(@Param("ids") Collection<Long> ids);

    /**
     * Share-locks the community's row until the caller's transaction ends and returns whether it is
     * archived, read from the locked row (empty when there is no such community). Native and scalar so
     * the answer never comes from an entity loaded before the lock. The share lock conflicts with {@link #lock},
     * which an archive takes, but not with other joins, so an archive and a join cannot both pass.
     * {@code MANDATORY}: a call outside a transaction would release the lock immediately.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select archived_at is not null from community where id = :id for share", nativeQuery = true)
    Optional<Boolean> lockArchivedForShare(@Param("id") Long id);

    /**
     * Locks the community's row against every other change and every share lock until the caller's transaction ends.
     * A transaction takes this lock at once or not at all: two that hold the share lock and both ask for this one wait
     * for each other. An entity loaded before keeps its old state, so it has to be refreshed after.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select id from community where id = :id for no key update", nativeQuery = true)
    Long lock(@Param("id") Long id);
}
