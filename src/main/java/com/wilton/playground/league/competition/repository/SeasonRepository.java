package com.wilton.playground.league.competition.repository;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeasonRepository extends JpaRepository<Season, Long> {

    /**
     * Locks the season {@code FOR UPDATE} until the transaction ends, so no game can be put into it meanwhile: a game's
     * foreign key check takes {@code FOR KEY SHARE} on this row, which Hibernate's {@code PESSIMISTIC_WRITE} would let
     * through. Empty when there is no such season.
     */
    @Query(value = "SELECT id FROM season WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Long> lockAgainstNewGames(@Param("id") Long id);

    @Query(value = "SELECT id FROM season WHERE id = :id FOR KEY SHARE", nativeQuery = true)
    Optional<Long> lockForNewGame(@Param("id") Long id);

    @Query("select s.leagueId from Season s where s.id = :id")
    Optional<Long> findLeagueIdById(@Param("id") Long id);

    @Query("select l.sportType from Season s join League l on l.id = s.leagueId where s.id = :id")
    Optional<SportType> findSportTypeById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Season> findWithLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Season> findWithShareLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Season> findWithLockByLeagueIdAndStatusOrderByIdAsc(Long leagueId, SeasonStatus status);

    Optional<Season> findByCreatedByAndRequestId(Long createdBy, UUID requestId);

    List<Season> findByLeagueId(Long leagueId);

    Optional<Season> findByIdAndLeagueId(Long id, Long leagueId);

    List<Season> findByStatusAndEndDateBefore(SeasonStatus status, LocalDate endDate);

    Window<Season> findByLeagueId(Long leagueId, ScrollPosition position, Limit limit, Sort sort);

    Window<Season> findByLeagueIdAndStatus(
            Long leagueId, SeasonStatus status, ScrollPosition position, Limit limit, Sort sort);

    List<Season> findByLeagueIdInAndStatus(Collection<Long> leagueIds, SeasonStatus status);
}
