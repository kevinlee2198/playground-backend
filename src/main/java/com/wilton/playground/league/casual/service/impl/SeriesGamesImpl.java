package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSourceDateRow;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.service.SeriesGames;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SeriesGamesImpl implements SeriesGames {

    private static final Logger log = LoggerFactory.getLogger(SeriesGamesImpl.class);

    static final int DAYS_AHEAD = 14;

    private final GameSeriesRepository gameSeriesRepository;
    private final SeriesTimeZones seriesTimeZones;
    private final OwnerArchiveGate ownerArchiveGate;
    private final GameRepository gameRepository;
    private final GameCommands gameCommands;
    private final Clock clock;

    @Autowired
    SeriesGamesImpl(
            GameSeriesRepository gameSeriesRepository,
            SeriesTimeZones seriesTimeZones,
            OwnerArchiveGate ownerArchiveGate,
            GameRepository gameRepository,
            GameCommands gameCommands) {
        this(gameSeriesRepository, seriesTimeZones, ownerArchiveGate, gameRepository, gameCommands, Clock.systemUTC());
    }

    SeriesGamesImpl(
            GameSeriesRepository gameSeriesRepository,
            SeriesTimeZones seriesTimeZones,
            OwnerArchiveGate ownerArchiveGate,
            GameRepository gameRepository,
            GameCommands gameCommands,
            Clock clock) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.seriesTimeZones = seriesTimeZones;
        this.ownerArchiveGate = ownerArchiveGate;
        this.gameRepository = gameRepository;
        this.gameCommands = gameCommands;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findIdsOfRunningSeries() {
        LocalDate yesterdayAtTheLatest =
                LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1);
        return gameSeriesRepository.findIdsWithoutALastDayBefore(yesterdayAtTheLatest);
    }

    @Override
    @Transactional
    public void makeAhead(Long seriesId) {
        Optional<Long> groupId = gameSeriesRepository.findGroupIdById(seriesId);
        if (groupId.isEmpty() || ownerArchiveGate.lockArchived(groupId.get())) {
            return;
        }
        gameSeriesRepository.findByIdForUpdate(seriesId).ifPresent(this::makeMissingGames);
    }

    private void makeMissingGames(GameSeries series) {
        String timeZone = seriesTimeZones.zoneOf(series);
        Instant now = clock.instant();
        LocalDate today = now.atZone(ZoneId.of(timeZone)).toLocalDate();
        Set<LocalDate> datesWithAGame =
                gameRepository
                        .findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(List.of(series.getId()), today)
                        .stream()
                        .map(GameSourceDateRow::getSourceOccurrenceDate)
                        .collect(Collectors.toSet());
        for (LocalDate date : SeriesDates.between(series, today, today.plusDays(DAYS_AHEAD))) {
            if (!series.isSkipped(date)
                    && !datesWithAGame.contains(date)
                    && SeriesDates.startOf(series, date, timeZone).isAfter(now)) {
                Game game = gameCommands.createWithoutAnOwner(gameOn(series, date, timeZone));
                log.debug("Game {} made for series {} on {}", game.getId(), series.getId(), date);
            }
        }
    }

    private static CreateGameRequest gameOn(GameSeries series, LocalDate date, String timeZone) {
        CreateGameRequest request = new CreateGameRequest();
        request.setLocalStart(SeriesDates.localStart(series, date));
        request.setTimeZone(timeZone);
        request.setPlace(series.getPlace());
        request.setDuration(Duration.ofMinutes(series.getDurationMinutes()));
        request.setPlaces(series.getPlaces());
        request.setVisibility(GameVisibility.PRIVATE);
        request.setGroupId(series.getGroupId());
        request.setSourceSeriesId(series.getId());
        request.setSourceOccurrenceDate(date);
        request.setMetadata(series.getGameDefaults());
        return request;
    }
}
