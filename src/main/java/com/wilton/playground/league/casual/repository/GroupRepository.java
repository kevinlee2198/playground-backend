package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.Group;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface GroupRepository extends JpaRepository<Group, Long> {

    Optional<Group> findBySlug(String slug);

    boolean existsBySlug(String slug);

    List<Group> findByIdIn(Collection<Long> ids);

    /**
     * Share-locks the group row until the caller's transaction ends and returns whether it is
     * archived, read from the locked row (empty when there is no such group). Native and scalar so
     * no managed, versioned entity is lock-upgraded. The share lock conflicts with the archive's
     * UPDATE but not with other joins, so an archive and a join cannot both pass (A2a D4).
     * {@code MANDATORY}: a call outside a transaction would release the lock immediately.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select status = 'ARCHIVED' from casual_group where id = :id for share", nativeQuery = true)
    Optional<Boolean> lockArchivedForShare(@Param("id") Long id);
}
