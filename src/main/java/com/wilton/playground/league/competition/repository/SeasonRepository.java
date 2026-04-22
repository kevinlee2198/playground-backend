package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SeasonRepository extends JpaRepository<Season, Long> {

    List<Season> findByLeagueIdAndStatus(Long leagueId, SeasonStatus status);

    List<Season> findByLeagueId(Long leagueId);

    List<Season> findByStatusAndEndDateBefore(SeasonStatus status, LocalDate endDate);

    Window<Season> findByLeagueId(Long leagueId, ScrollPosition position, Limit limit, Sort sort);

    Window<Season> findByLeagueIdAndStatus(
            Long leagueId, SeasonStatus status, ScrollPosition position, Limit limit, Sort sort);

    List<Season> findByLeagueIdInAndStatus(Collection<Long> leagueIds, SeasonStatus status);

    Optional<Season> findFirstByLeagueIdAndStatusOrderByIdDesc(Long leagueId, SeasonStatus status);
}
