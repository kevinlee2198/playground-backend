package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaguePlayerRepository extends JpaRepository<LeaguePlayer, Long> {

    Optional<LeaguePlayer> findByLeagueIdAndUserIdAndStatusNot(Long leagueId, Long userId, PlayerStatus status);

    Optional<LeaguePlayer> findByLeagueIdAndUserId(Long leagueId, Long userId);

    List<LeaguePlayer> findByLeagueIdAndStatus(Long leagueId, PlayerStatus status);

    Window<LeaguePlayer> findByLeagueIdAndStatus(
            Long leagueId, PlayerStatus status, ScrollPosition position, Limit limit, Sort sort);

    List<LeaguePlayer> findByLeagueId(Long leagueId);

    List<LeaguePlayer> findByIdIn(Collection<Long> ids);
}
