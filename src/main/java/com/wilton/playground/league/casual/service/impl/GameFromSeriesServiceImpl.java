package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceOutsideMaterializationWindowException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameFromSeriesServiceImpl implements GameFromSeriesService {

    private static final Logger log = LoggerFactory.getLogger(GameFromSeriesServiceImpl.class);

    static final int MATERIALIZATION_WINDOW_DAYS = 7;

    private final SeriesAccess seriesAccess;
    private final SeriesTimeZones seriesTimeZones;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final GameService gameService;
    private final GameRepository gameRepository;
    private final Clock clock;

    @Autowired
    GameFromSeriesServiceImpl(
            SeriesAccess seriesAccess,
            SeriesTimeZones seriesTimeZones,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameRepository gameRepository) {
        this(seriesAccess, seriesTimeZones, occurrenceCalculator, gameService, gameRepository, Clock.systemUTC());
    }

    GameFromSeriesServiceImpl(
            SeriesAccess seriesAccess,
            SeriesTimeZones seriesTimeZones,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameRepository gameRepository,
            Clock clock) {
        this.seriesAccess = seriesAccess;
        this.seriesTimeZones = seriesTimeZones;
        this.occurrenceCalculator = occurrenceCalculator;
        this.gameService = gameService;
        this.gameRepository = gameRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public MaterializationResult createGameFromSeriesOccurrence(
            Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal) {
        GameSeries series =
                seriesAccess.lockAsMemberOfActiveGroup(seriesId, PlaygroundResourceAction.MATERIALIZE, principal);
        if (series.getStatus() != GameSeriesStatus.ACTIVE) {
            throw new GameSeriesEndedException(seriesId);
        }
        String timeZone = seriesTimeZones.zoneOf(series);
        requireMaterializable(series, timeZone, occurrenceDate);

        Optional<Game> existing = gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, occurrenceDate);
        if (existing.isPresent()) {
            return new MaterializationResult(existing.get(), false);
        }

        Game game = gameService.createGame(toCreateGameRequest(series, timeZone, occurrenceDate), principal);
        log.debug("GameSeries {} occurrence {} materialized as game {}", seriesId, occurrenceDate, game.getId());
        return new MaterializationResult(game, true);
    }

    private void requireMaterializable(GameSeries series, String timeZone, LocalDate occurrenceDate) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(timeZone)));
        LocalDate earliest = today.minusDays(MATERIALIZATION_WINDOW_DAYS);
        LocalDate latest = today.plusDays(MATERIALIZATION_WINDOW_DAYS);
        if (occurrenceDate.isBefore(earliest) || occurrenceDate.isAfter(latest)) {
            throw new OccurrenceOutsideMaterializationWindowException(series.getId(), occurrenceDate, earliest, latest);
        }
        if (series.isSkipped(occurrenceDate)) {
            throw new OccurrenceSkippedException(series.getId(), occurrenceDate);
        }
        if (!occurrenceCalculator.isOccurrence(series, occurrenceDate)) {
            throw new InvalidOccurrenceDateException(series.getId(), occurrenceDate);
        }
    }

    private CreateGameRequest toCreateGameRequest(GameSeries series, String timeZone, LocalDate occurrenceDate) {
        CreateGameRequest request = new CreateGameRequest();
        request.setLocalStart(occurrenceCalculator.localStart(series, occurrenceDate));
        request.setTimeZone(timeZone);
        request.setPlace(series.getPlace());
        request.setDuration(Duration.ofMinutes(series.getDurationMinutes()));
        request.setVisibility(GameVisibility.PRIVATE);
        request.setGroupId(series.getGroupId());
        request.setSourceSeriesId(series.getId());
        request.setSourceOccurrenceDate(occurrenceDate);
        request.setMetadata(series.getGameDefaults());
        return request;
    }
}
