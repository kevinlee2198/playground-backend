package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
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

    GameSeries endGameSeries(Long seriesId, PlaygroundPrincipal principal);

    GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    List<GameSeriesOccurrence> upcomingOccurrences(
            Long seriesId, LocalDate from, LocalDate to, PlaygroundPrincipal principal);

    Map<SeriesDate, GameSeriesOccurrence> findOccurrences(Collection<SeriesDate> keys, PlaygroundPrincipal principal);

    List<GameSeriesOccurrence> expandAllSeriesInWindow(Long groupId, String timezone, Instant from, Instant to);

    Optional<GameSeries> findInGroup(Long seriesId, Long groupId);

    List<Long> findActiveSeriesIds();

    Window<GameSeries> findForGroup(
            Long groupId, GameSeriesStatus status, Scrollable scrollable, PlaygroundPrincipal principal);

    Map<Long, GameSeries> findReadableByIds(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
