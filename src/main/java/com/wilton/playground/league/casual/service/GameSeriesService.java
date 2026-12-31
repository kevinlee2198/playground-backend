package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameSeriesService {

    GameSeries createGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal);

    Optional<GameSeries> findCreatedGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal);

    GameSeries updateGameSeries(UpdateGameSeriesRequest request, PlaygroundPrincipal principal);

    /**
     * Has the games of the group's series without a place on the map follow the group's new time zone, at the same clock
     * time. Asks no permission. Runs in the caller's transaction, which has changed the group and holds its lock.
     */
    void followTheGroupsTimeZone(Group group, Long actorId);

    GameSeries endGameSeries(Long seriesId, LocalDate lastDay, PlaygroundPrincipal principal);

    GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    Map<Long, List<Game>> findComingGames(Collection<Long> seriesIds);

    List<SeriesDate> findComingDatesWithoutAGame(Long groupId, Instant to);

    Optional<GameSeries> findInGroup(Long seriesId, Long groupId);

    Window<GameSeries> findForGroup(Long groupId, Scrollable scrollable, PlaygroundPrincipal principal);

    Map<Long, GameSeries> findReadableByIds(Collection<Long> seriesIds, PlaygroundPrincipal principal);

    /**
     * Which of these games that have not started differ from their series in a value. None for whoever may not read the
     * series.
     *
     * @param seriesIdsByGameId the series each game was made from
     */
    Set<Long> findGamesChangedByHand(Map<Long, Long> seriesIdsByGameId, PlaygroundPrincipal principal);
}
