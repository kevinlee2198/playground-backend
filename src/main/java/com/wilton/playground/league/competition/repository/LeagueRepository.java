package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.League;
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

public interface LeagueRepository extends JpaRepository<League, Long>, JpaSpecificationExecutor<League> {

    Window<League> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<League> findByIdIn(Collection<Long> ids);

    @Query("select l.id from League l where l.organizationId in :organizationIds")
    Set<Long> findIdsByOrganizationIdIn(@Param("organizationIds") Collection<Long> organizationIds);

    @Query("select l.id as id, l.organizationId as organizationId, l.visibility as visibility from League l"
            + " where l.id = :id")
    Optional<LeagueAuthRow> findAuthRowById(@Param("id") Long id);
}
