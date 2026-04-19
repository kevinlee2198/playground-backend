package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaguePlayerRepository extends JpaRepository<LeaguePlayer, Long> {

    Optional<LeaguePlayer> findByLeagueIdAndUserIdAndStatusNot(Long leagueId, Long userId, PlayerStatus status);

    List<LeaguePlayer> findByLeagueIdAndStatus(Long leagueId, PlayerStatus status);

    List<LeaguePlayer> findByLeagueId(Long leagueId);
}
