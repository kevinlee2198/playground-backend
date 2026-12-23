package com.wilton.playground.league.competition.repository;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface LeagueRepository extends JpaRepository<League, Long>, JpaSpecificationExecutor<League> {

    Optional<League> findByOrganizationIdAndSlug(Long organizationId, String slug);

    boolean existsByOrganizationIdAndSlug(Long organizationId, String slug);

    Window<League> findByVisibilityAndStatus(
            LeagueVisibility visibility, LeagueStatus status, ScrollPosition position, Limit limit, Sort sort);

    Window<League> findByVisibilityAndStatusAndSportType(
            LeagueVisibility visibility,
            LeagueStatus status,
            SportType sportType,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<League> findByVisibilityAndStatusAndNameContainingIgnoreCase(
            LeagueVisibility visibility,
            LeagueStatus status,
            String nameFragment,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<League> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<League> findByIdIn(Collection<Long> ids);

    @Query("select l.id from League l where l.id in :ids and l.status = :status")
    Set<Long> findIdsByIdInAndStatus(@Param("ids") Collection<Long> ids, @Param("status") LeagueStatus status);

    @Query("select l.id from League l where l.organizationId in :organizationIds")
    Set<Long> findIdsByOrganizationIdIn(@Param("organizationIds") Collection<Long> organizationIds);

    @Query("select l.id as id, l.organizationId as organizationId, l.visibility as visibility from League l"
            + " where l.id = :id")
    Optional<LeagueAuthRow> findAuthRowById(@Param("id") Long id);

    /**
     * Share-locks the league row until the caller's transaction ends and returns whether it is
     * archived, read from the locked row (empty when there is no such league). Native and scalar so
     * no managed, versioned entity is lock-upgraded. The share lock conflicts with the archive's
     * UPDATE but not with other joins, so an archive and a join cannot both pass.
     * {@code MANDATORY}: a call outside a transaction would release the lock immediately.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select status = 'ARCHIVED' from league where id = :id for share", nativeQuery = true)
    Optional<Boolean> lockArchivedForShare(@Param("id") Long id);
}
