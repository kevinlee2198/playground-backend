package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.Division;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DivisionRepository extends JpaRepository<Division, Long> {

    List<Division> findBySeasonIdInOrderByCreatedDateAscIdAsc(Collection<Long> seasonIds);

    Optional<Division> findBySeasonIdAndRequestId(Long seasonId, UUID requestId);

    boolean existsByIdAndSeasonId(Long id, Long seasonId);

    long countBySeasonId(Long seasonId);

    boolean existsByIdAndSeasonId(Long id, Long seasonId);

    @Query("select d from Division d where d.seasonId = :seasonId and lower(d.name) = lower(:name)")
    Optional<Division> findByNameInAnyCase(@Param("seasonId") Long seasonId, @Param("name") String name);

    @Query("select s.leagueId from Division d join Season s on s.id = d.seasonId where d.id = :id")
    Optional<Long> findLeagueIdById(@Param("id") Long id);
}
