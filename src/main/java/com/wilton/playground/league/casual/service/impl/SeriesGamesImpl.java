package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSourceDateRow;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.SeriesRegular;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.SeriesRegularRepository;
import com.wilton.playground.league.casual.service.SeriesGames;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.domain.Person;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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

    private static final int DAYS_AHEAD = 14;

    private final GameSeriesRepository gameSeriesRepository;
    private final SeriesRegularRepository seriesRegularRepository;
    private final SeriesTimeZones seriesTimeZones;
    private final OwnerArchiveGate ownerArchiveGate;
    private final GameRepository gameRepository;
    private final GameCommands gameCommands;
    private final Clock clock;

    @Autowired
    SeriesGamesImpl(
            GameSeriesRepository gameSeriesRepository,
            SeriesRegularRepository seriesRegularRepository,
            SeriesTimeZones seriesTimeZones,
            OwnerArchiveGate ownerArchiveGate,
            GameRepository gameRepository,
            GameCommands gameCommands) {
        this(
                gameSeriesRepository,
                seriesRegularRepository,
                seriesTimeZones,
                ownerArchiveGate,
                gameRepository,
                gameCommands,
                Clock.systemUTC());
    }

    SeriesGamesImpl(
            GameSeriesRepository gameSeriesRepository,
            SeriesRegularRepository seriesRegularRepository,
            SeriesTimeZones seriesTimeZones,
            OwnerArchiveGate ownerArchiveGate,
            GameRepository gameRepository,
            GameCommands gameCommands,
            Clock clock) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.seriesRegularRepository = seriesRegularRepository;
        this.seriesTimeZones = seriesTimeZones;
        this.ownerArchiveGate = ownerArchiveGate;
        this.gameRepository = gameRepository;
        this.gameCommands = gameCommands;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findIdsOfRunningSeries() {
        return gameSeriesRepository.findIdsWithoutALastDayBefore(SeriesDates.earliestTodayAnywhere(clock.instant()));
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
        LocalDate today = TimeZones.clockTimeOf(now, timeZone).toLocalDate();
        Set<LocalDate> datesWithAGame =
                gameRepository
                        .findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(List.of(series.getId()), today)
                        .stream()
                        .map(GameSourceDateRow::getSourceOccurrenceDate)
                        .collect(Collectors.toSet());
        List<LocalDate> missing =
                SeriesDates.comingWithoutAGame(series, timeZone, now, today.plusDays(DAYS_AHEAD), datesWithAGame)
                        .stream()
                        .filter(date -> !date.skipped())
                        .map(SeriesDate::date)
                        .toList();
        if (missing.isEmpty()) {
            return;
        }
        List<Person> regulars = seriesRegularRepository.findInOrder(List.of(series.getId())).stream()
                .map(SeriesRegular::getPerson)
                .toList();
        for (LocalDate date : missing) {
            Game game = gameCommands.createWithoutAnOwner(gameOn(series, date, timeZone), regulars);
            log.debug("Game {} made for series {} on {}", game.getId(), series.getId(), date);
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
