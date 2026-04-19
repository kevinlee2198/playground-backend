package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SeasonRepository extends JpaRepository<Season, Long> {

    List<Season> findByLeagueIdAndStatus(Long leagueId, SeasonStatus status);

    List<Season> findByLeagueId(Long leagueId);

    List<Season> findByStatusAndEndDateBefore(SeasonStatus status, LocalDate endDate);
}
