package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface GameSeriesService {

    GameSeries createGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal);

    GameSeries updateGameSeries(UpdateGameSeriesRequest request, PlaygroundPrincipal principal);

    GameSeries endGameSeries(Long seriesId, LocalDate lastDay, PlaygroundPrincipal principal);

    GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    /** The games of each series that start later than now, earliest first. Asks no permission. */
    Map<Long, List<Game>> findComingGames(Collection<Long> seriesIds);

    /** The dates of the group's series that have no game and start later than now, until {@code to}. */
    List<SeriesDate> findComingDatesWithoutAGame(Long groupId, Instant to);

    Optional<GameSeries> findInGroup(Long seriesId, Long groupId);

    Window<GameSeries> findForGroup(Long groupId, Scrollable scrollable, PlaygroundPrincipal principal);

    Map<Long, GameSeries> findReadableByIds(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
