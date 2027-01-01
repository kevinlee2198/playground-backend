package com.wilton.playground.league.casual.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSourceDateRow;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.SeriesGames;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.ReplacedGameSeries;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.DateHasItsGameException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameSeriesServiceImpl implements GameSeriesService {

    private static final Logger log = LoggerFactory.getLogger(GameSeriesServiceImpl.class);

    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final LeaguePermissionContext permissionContext;
    private final SeriesAccess seriesAccess;
    private final SeriesTimeZones seriesTimeZones;
    private final SeriesGames seriesGames;
    private final GameRepository gameRepository;
    private final SeriesGameCommands seriesGameCommands;
    private final OwnerArchiveGate ownerArchiveGate;
    private final Clock clock;

    @Autowired
    GameSeriesServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            SeriesAccess seriesAccess,
            SeriesTimeZones seriesTimeZones,
            SeriesGames seriesGames,
            GameRepository gameRepository,
            SeriesGameCommands seriesGameCommands,
            OwnerArchiveGate ownerArchiveGate) {
        this(
                gameSeriesRepository,
                groupRepository,
                permissionContext,
                seriesAccess,
                seriesTimeZones,
                seriesGames,
                gameRepository,
                seriesGameCommands,
                ownerArchiveGate,
                Clock.systemUTC());
    }

    GameSeriesServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            SeriesAccess seriesAccess,
            SeriesTimeZones seriesTimeZones,
            SeriesGames seriesGames,
            GameRepository gameRepository,
            SeriesGameCommands seriesGameCommands,
            OwnerArchiveGate ownerArchiveGate,
            Clock clock) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.permissionContext = permissionContext;
        this.seriesAccess = seriesAccess;
        this.seriesTimeZones = seriesTimeZones;
        this.seriesGames = seriesGames;
        this.gameRepository = gameRepository;
        this.seriesGameCommands = seriesGameCommands;
        this.ownerArchiveGate = ownerArchiveGate;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Game>> findComingGames(Collection<Long> seriesIds) {
        return gameRepository
                .findBySourceSeriesIdInAndStartDateAfterOrderByStartDateAscIdAsc(seriesIds, clock.instant())
                .stream()
                .collect(Collectors.groupingBy(Game::getSourceSeriesId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<SeriesDate> findComingDatesWithoutAGame(Long groupId, Instant to) {
        List<GameSeries> seriesOfTheGroup = gameSeriesRepository.findByGroupIdOrderByIdAsc(groupId);
        if (seriesOfTheGroup.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        Map<Long, Set<LocalDate>> datesWithAGame = gameRepository
                .findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(
                        seriesOfTheGroup.stream().map(GameSeries::getId).toList(),
                        SeriesDates.earliestTodayAnywhere(now))
                .stream()
                .collect(Collectors.groupingBy(
                        GameSourceDateRow::getSourceSeriesId,
                        Collectors.mapping(GameSourceDateRow::getSourceOccurrenceDate, Collectors.toSet())));

        List<SeriesDate> result = new ArrayList<>();
        for (GameSeries series : seriesOfTheGroup) {
            String timeZone = seriesTimeZones.zoneOf(series);
            LocalDate lastDate = TimeZones.clockTimeOf(to, timeZone).toLocalDate();
            Set<LocalDate> made = datesWithAGame.getOrDefault(series.getId(), Set.of());
            SeriesDates.comingWithoutAGame(series, timeZone, now, lastDate, made).stream()
                    .filter(date -> !date.start().isAfter(to))
                    .forEach(result::add);
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSeries> findForGroup(
            Long groupId, boolean onlyRunning, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!permissionContext.isAllowed(principal, resource(groupId, null), PlaygroundResourceAction.LIST)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        Specification<GameSeries> ofTheGroup = (root, query, cb) -> cb.equal(root.get("groupId"), groupId);
        return gameSeriesRepository.findBy(
                onlyRunning ? ofTheGroup.and(running(groupId)) : ofTheGroup,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    private Specification<GameSeries> running(Long groupId) {
        Instant now = clock.instant();
        LocalDate earliestToday = SeriesDates.earliestTodayAnywhere(now);
        Set<Long> endedSinceThen =
                gameSeriesRepository
                        .findByGroupIdAndLastDayBetween(groupId, earliestToday, earliestToday.plusDays(1))
                        .stream()
                        .filter(series -> seriesTimeZones.hasEnded(series, now))
                        .map(GameSeries::getId)
                        .collect(Collectors.toSet());
        return (root, query, cb) -> cb.and(
                cb.or(cb.isNull(root.get("lastDay")), cb.greaterThanOrEqualTo(root.get("lastDay"), earliestToday)),
                cb.not(root.get("id").in(endedSinceThen)));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<GameSeries> findInGroup(Long seriesId, Long groupId) {
        return gameSeriesRepository.findByIdAndGroupId(seriesId, groupId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameSeries> findReadableByIds(Collection<Long> seriesIds, PlaygroundPrincipal principal) {
        if (seriesIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Boolean> readableByGroupId = new HashMap<>();
        Map<Long, GameSeries> readable = new HashMap<>();
        for (GameSeries series : gameSeriesRepository.findAllById(seriesIds)) {
            boolean canRead = readableByGroupId.computeIfAbsent(
                    series.getGroupId(),
                    groupId -> permissionContext.isAllowed(
                            principal, resource(groupId, null), PlaygroundResourceAction.READ));
            if (canRead) {
                readable.put(series.getId(), series);
            }
        }
        return readable;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findGamesChangedByHand(Map<Long, Long> seriesIdsByGameId, PlaygroundPrincipal principal) {
        Map<Long, SeriesGameValues> valuesBySeriesId =
                findReadableByIds(Set.copyOf(seriesIdsByGameId.values()), principal).values().stream()
                        .collect(Collectors.toMap(GameSeries::getId, GameSeriesServiceImpl::valuesOf));
        return valuesBySeriesId.isEmpty()
                ? Set.of()
                : seriesGameCommands.findChangedByHand(seriesIdsByGameId.keySet(), valuesBySeriesId, principal);
    }

    private static SeriesGameValues valuesOf(GameSeries series) {
        return new SeriesGameValues(
                series.getStartTime(),
                Duration.ofMinutes(series.getDurationMinutes()),
                series.getPlaces(),
                series.getPlace(),
                series.getGameDefaults());
    }

    @Override
    @Transactional
    public GameSeries createGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal) {
        Long groupId = request.groupId();
        Optional<GameSeries> created = findCreatedGameSeries(request, principal);
        if (created.isPresent()) {
            return created.get();
        }
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);
        if (request.days().isEmpty()
                || (request.lastDay() != null && request.lastDay().isBefore(request.firstDay()))) {
            throw new InputNotAcceptedException();
        }

        GameSeries series = new GameSeries();
        series.setRequestId(request.requestId());
        series.setGroupId(groupId);
        series.setName(request.name());
        series.setEveryWeeks(request.everyWeeks());
        series.setDays(request.days().stream().distinct().sorted().toArray(DayOfWeek[]::new));
        series.setFirstDay(request.firstDay());
        series.setLastDay(request.lastDay());
        series.setStartTime(request.startTime());
        series.setDurationMinutes(request.durationMinutes());
        series.setPlaces(request.places());
        seriesTimeZones.setPlace(series, request.place());
        series.setSportType(request.gameDefaults().sportType());
        series.setGameDefaults(request.gameDefaults());
        GameSeries saved = gameSeriesRepository.saveAndFlush(series);
        log.debug("GameSeries {} created in group {}", saved.getId(), groupId);
        if (request.replaces() != null) {
            GameSeries ended = endFor(saved, request.replaces(), principal);
            saved.setSkipDates(Arrays.stream(ended.getSkipDates())
                    .filter(date -> date.isAfter(ended.getLastDay()) || !date.isBefore(saved.getFirstDay()))
                    .toArray(LocalDate[]::new));
        }
        seriesGames.makeAhead(saved.getId());
        return saved;
    }

    private GameSeries endFor(GameSeries newSeries, ReplacedGameSeries replaced, PlaygroundPrincipal principal) {
        Long seriesId = replaced.seriesId();
        gameSeriesRepository
                .findGroupIdById(seriesId)
                .filter(newSeries.getGroupId()::equals)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
        return end(seriesId, replaced.lastDay(), newSeries.getId(), principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<GameSeries> findCreatedGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal) {
        Long groupId = request.groupId();
        if (!groupRepository.existsById(groupId)) {
            throw new GroupNotFoundException(groupId);
        }
        requireMayCreateIn(groupId, principal);
        return gameSeriesRepository.findByGroupIdAndRequestId(groupId, request.requestId());
    }

    @Override
    @Transactional
    public GameSeries updateGameSeries(UpdateGameSeriesRequest request, PlaygroundPrincipal principal) {
        GameSeries series =
                seriesAccess.lockInActiveGroup(request.seriesId(), PlaygroundResourceAction.UPDATE, principal);
        requireNotEnded(series);
        SeriesGameValues before = valuesOf(series);
        String previousTimeZone = series.getTimeZone();
        if (request.gameDefaults() != null) {
            if (request.gameDefaults().sportType() != series.getSportType()) {
                throw new InvalidRequestException();
            }
            series.setGameDefaults(request.gameDefaults());
        }
        if (request.startTime() != null) {
            series.setStartTime(request.startTime());
        }
        if (request.durationMinutes() != null) {
            series.setDurationMinutes(request.durationMinutes());
        }
        callIfNotOmitted(request.name(), series::setName);
        callIfNotOmitted(request.places(), series::setPlaces);
        callIfNotOmitted(request.place(), place -> seriesTimeZones.setPlace(series, place));
        callIfNotOmitted(request.court(), court -> series.setPlace(Place.atCourt(series.getPlace(), court)));

        GameSeries saved = gameSeriesRepository.save(series);
        boolean timeZoneChanged = !Objects.equals(saved.getTimeZone(), previousTimeZone);
        seriesGameCommands.change(
                saved.getId(),
                before,
                valuesOf(saved),
                timeZoneChanged ? seriesTimeZones.zoneOf(saved) : null,
                principal.id());
        seriesGames.makeAhead(saved.getId());
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void followTheGroupsTimeZone(Group group, Long actorId) {
        for (GameSeries series :
                gameSeriesRepository.findWithLockByGroupIdAndTimeZoneIsNullOrderByIdAsc(group.getId())) {
            SeriesGameValues values = valuesOf(series);
            seriesGameCommands.change(series.getId(), values, values, group.getTimezone(), actorId);
            seriesGames.makeAhead(series.getId());
        }
    }

    @Override
    @Transactional
    public GameSeries endGameSeries(Long seriesId, LocalDate lastDay, PlaygroundPrincipal principal) {
        return end(seriesId, lastDay, null, principal);
    }

    private GameSeries end(Long seriesId, LocalDate lastDay, Long newSeriesId, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockInActiveGroup(seriesId, PlaygroundResourceAction.END, principal);
        if (lastDay.equals(series.getLastDay())) {
            return series;
        }
        requireNotEnded(series);
        if (lastDay.isBefore(seriesTimeZones.todayAt(series, clock.instant()))) {
            throw new InputNotAcceptedException();
        }
        series.setLastDay(lastDay);
        GameSeries saved = gameSeriesRepository.save(series);
        seriesGameCommands.end(seriesId, lastDay, newSeriesId, principal.id());
        seriesGames.makeAhead(seriesId);
        return saved;
    }

    @Override
    @Transactional
    public GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockInActiveGroup(seriesId, PlaygroundResourceAction.ADD_SKIP_DATE, principal);
        if (series.isSkipped(date)) {
            return series;
        }
        requireNotEnded(series);
        if (!SeriesDates.isComing(series, seriesTimeZones.zoneOf(series), clock.instant(), date)) {
            throw new InputNotAcceptedException();
        }
        if (gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .isPresent()) {
            throw new DateHasItsGameException(seriesId, date);
        }
        series.setSkipDates(Stream.concat(Arrays.stream(series.getSkipDates()), Stream.of(date))
                .sorted()
                .toArray(LocalDate[]::new));
        return gameSeriesRepository.save(series);
    }

    @Override
    @Transactional
    public GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series =
                seriesAccess.lockInActiveGroup(seriesId, PlaygroundResourceAction.REMOVE_SKIP_DATE, principal);
        if (!series.isSkipped(date)) {
            return series;
        }
        requireNotEnded(series);
        series.setSkipDates(Arrays.stream(series.getSkipDates())
                .filter(d -> !d.equals(date))
                .toArray(LocalDate[]::new));
        GameSeries saved = gameSeriesRepository.save(series);
        seriesGames.makeAhead(seriesId);
        return saved;
    }

    private void requireNotEnded(GameSeries series) {
        if (seriesTimeZones.hasEnded(series, clock.instant())) {
            throw new GameSeriesEndedException(series.getId());
        }
    }

    private void requireMayCreateIn(Long groupId, PlaygroundPrincipal principal) {
        PermissionResource resource = resource(groupId, null);
        if (permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.CREATE)) {
            return;
        }
        if (!permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
            throw new GroupNotFoundException(groupId);
        }
        throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
    }

    static PermissionResource resource(Long groupId, Long seriesId) {
        return LeaguePermissionContext.resourceIn(groupId, ResourceKinds.GAME_SERIES, seriesId);
    }
}
