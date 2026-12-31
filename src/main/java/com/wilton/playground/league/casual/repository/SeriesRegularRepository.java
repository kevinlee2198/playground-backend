package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.SeriesRegular;
import com.wilton.playground.league.casual.domain.SeriesRegularId;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeriesRegularRepository extends JpaRepository<SeriesRegular, SeriesRegularId> {

    @EntityGraph(attributePaths = "person")
    @Query("select r from SeriesRegular r where r.id.seriesId in :seriesIds order by r.since, r.id.personId")
    List<SeriesRegular> findInOrder(@Param("seriesIds") Collection<Long> seriesIds);

    @Query("select r.id.seriesId from SeriesRegular r where r.id.seriesId in :seriesIds and r.person.userId = :userId")
    Set<Long> findSeriesIdsOfRegular(@Param("seriesIds") Collection<Long> seriesIds, @Param("userId") Long userId);
}
