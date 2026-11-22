package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.rrule.RecurrenceField;
import com.wilton.playground.league.casual.rrule.RruleSubset;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrences;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameSeriesServiceImpl implements GameSeriesService {

    private static final Logger log = LoggerFactory.getLogger(GameSeriesServiceImpl.class);

    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final LeaguePermissionContext permissionContext;
    private final SeriesAccess seriesAccess;
    private final RruleValidator rruleValidator;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final GameRepository gameRepository;
    private final OccurrenceRsvpService occurrenceRsvpService;
    private final StandingRsvpService standingRsvpService;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    public GameSeriesServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            SeriesAccess seriesAccess,
            RruleValidator rruleValidator,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameRepository gameRepository,
            OccurrenceRsvpService occurrenceRsvpService,
            StandingRsvpService standingRsvpService,
            OwnerArchiveGate ownerArchiveGate) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.permissionContext = permissionContext;
        this.seriesAccess = seriesAccess;
        this.rruleValidator = rruleValidator;
        this.occurrenceCalculator = occurrenceCalculator;
        this.gameRepository = gameRepository;
        this.occurrenceRsvpService = occurrenceRsvpService;
        this.standingRsvpService = standingRsvpService;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameSeriesOccurrence> upcomingOccurrences(
            Long seriesId, LocalDate from, LocalDate to, PlaygroundPrincipal principal) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        GameSeries series = requireSeries(seriesId);
        if (!permissionContext.isAllowed(
                principal, resource(series.getGroupId(), seriesId), PlaygroundResourceAction.READ)) {
            throw new GameSeriesNotFoundException(seriesId);
        }
        String timezone = requireGroup(series.getGroupId()).getTimezone();

        List<LocalDate> dates = occurrenceCalculator.occurrenceDates(series, timezone, from, to);
        if (dates.isEmpty()) {
            return List.of();
        }
        Map<LocalDate, Game> gamesByDate = new HashMap<>();
        for (Game game : gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(seriesId, dates)) {
            gamesByDate.put(game.getSourceOccurrenceDate(), game);
        }
        return dates.stream()
                .map(date -> toOccurrence(series, timezone, date, gamesByDate.get(date)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<SeriesDate, GameSeriesOccurrence> findOccurrences(
            Collection<SeriesDate> keys, PlaygroundPrincipal principal) {
        Map<SeriesDate, GameSeriesOccurrence> result = new HashMap<>();
        Map<Long, List<LocalDate>> datesBySeriesId = new HashMap<>();
        for (SeriesDate key : keys) {
            datesBySeriesId
                    .computeIfAbsent(key.seriesId(), _ -> new ArrayList<>())
                    .add(key.date());
        }
        Map<Long, String> timezoneByGroupId = new HashMap<>();
        for (GameSeries series :
                findReadableByIds(datesBySeriesId.keySet(), principal).values()) {
            String timezone = timezoneByGroupId.computeIfAbsent(
                    series.getGroupId(), groupId -> requireGroup(groupId).getTimezone());
            List<LocalDate> dates = datesBySeriesId.get(series.getId());
            Map<LocalDate, Game> gamesByDate = new HashMap<>();
            for (Game game : gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(series.getId(), dates)) {
                gamesByDate.put(game.getSourceOccurrenceDate(), game);
            }
            for (LocalDate date : dates) {
                Game game = gamesByDate.get(date);
                if (game != null || occurrenceCalculator.isOccurrence(series, timezone, date)) {
                    result.put(new SeriesDate(series.getId(), date), toOccurrence(series, timezone, date, game));
                }
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<GameSeriesOccurrence> expandAllSeriesInWindow(Long groupId, String timezone, Instant from, Instant to) {
        ZoneId zone = ZoneId.of(timezone);
        List<GameSeriesOccurrence> result = new ArrayList<>();
        for (GameSeries series : gameSeriesRepository.findByGroupIdAndStatus(groupId, GameSeriesStatus.ACTIVE)) {
            try {
                result.addAll(virtualOccurrencesInWindow(series, timezone, zone, from, to));
            } catch (RRuleInvalidException e) {
                log.warn("Series {} has an invalid rule; omitted from the window", series.getId(), e);
            }
        }
        return result;
    }

    private List<GameSeriesOccurrence> virtualOccurrencesInWindow(
            GameSeries series, String timezone, ZoneId zone, Instant from, Instant to) {
        // An occurrence that started before `from` but is still running overlaps the window.
        LocalDate fromDate = from.minus(Duration.ofMinutes(series.getDurationMinutes()))
                .atZone(zone)
                .toLocalDate();
        LocalDate toDate = to.atZone(zone).toLocalDate();
        List<LocalDate> dates = occurrenceCalculator.occurrenceDates(series, timezone, fromDate, toDate);
        if (dates.isEmpty()) {
            return List.of();
        }
        Set<LocalDate> materialized = new HashSet<>();
        for (Game game : gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(series.getId(), dates)) {
            materialized.add(game.getSourceOccurrenceDate());
        }
        List<GameSeriesOccurrence> result = new ArrayList<>();
        for (LocalDate date : dates) {
            if (materialized.contains(date)) {
                continue;
            }
            Instant start = occurrenceCalculator.startInstant(series, timezone, date);
            Instant end = occurrenceCalculator.endInstant(series, timezone, date);
            if (end.isAfter(from) && !start.isAfter(to)) {
                result.add(new GameSeriesOccurrence(series, date, start, series.isSkipped(date), null));
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findActiveSeriesIds() {
        return gameSeriesRepository.findByStatus(GameSeriesStatus.ACTIVE).stream()
                .map(GameSeries::getId)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameSeries> findForGroup(
            Long groupId, GameSeriesStatus status, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!permissionContext.isAllowed(principal, resource(groupId, null), PlaygroundResourceAction.LIST)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        return status == null
                ? gameSeriesRepository.findByGroupId(
                        groupId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : gameSeriesRepository.findByGroupIdAndStatus(
                        groupId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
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
        // group_member / group_admin derive from groupId alone, so one check per group suffices.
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

    /** A materialized occurrence reports the game's own start, not a recomputation from the current rule. */
    private GameSeriesOccurrence toOccurrence(GameSeries series, String timezone, LocalDate date, Game game) {
        Instant startInstant =
                game != null ? game.getStartDate() : occurrenceCalculator.startInstant(series, timezone, date);
        return new GameSeriesOccurrence(series, date, startInstant, series.isSkipped(date), game);
    }

    @Override
    @Transactional
    public GameSeries createGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal) {
        Group group = requireGroup(request.groupId());
        authorize(
                principal,
                group.getId(),
                null,
                PlaygroundResourceAction.CREATE,
                () -> new GroupNotFoundException(group.getId()));
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId());

        ZoneId zone = ZoneId.of(group.getTimezone());
        RruleSubset rule = WeeklyRecurrences.toSubset(request.recurrence(), zone);
        rruleValidator.validate(rule, request.dtstart(), zone, RecurrenceField.UNTIL_DATE);
        GameDefaults.requireMatching(request.sportType(), request.gameDefaults());
        requirePositive("durationMinutes", request.durationMinutes());
        if (request.maxParticipants() != null) {
            requirePositive("maxParticipants", request.maxParticipants());
        }

        GameSeries series = new GameSeries();
        series.setGroupId(group.getId());
        series.setName(request.name());
        series.setRrule(rule.toRrule());
        series.setDtstart(request.dtstart());
        series.setDurationMinutes(request.durationMinutes());
        series.setLocationName(request.locationName());
        series.setLocationGeo(request.locationGeo());
        series.setSportType(request.sportType());
        series.setGameDefaults(request.gameDefaults());
        series.setMaxParticipants(request.maxParticipants());
        series.setStatus(GameSeriesStatus.ACTIVE);
        GameSeries saved = gameSeriesRepository.save(series);
        log.debug("GameSeries {} created in group {}", saved.getId(), group.getId());
        return saved;
    }

    @Override
    @Transactional
    public GameSeries updateGameSeries(UpdateGameSeriesRequest request, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockAsAdmin(request.seriesId(), PlaygroundResourceAction.UPDATE, principal);
        Group group = requireGroup(series.getGroupId());
        requireActive(group);
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            throw new GameSeriesEndedException(series.getId());
        }
        if (request.expectedVersion() != null && !request.expectedVersion().equals(series.getVersion())) {
            throw new StaleWriteException("GameSeries", series.getId());
        }

        ArgumentValue<WeeklyRecurrence> recurrence = request.recurrence();
        if (recurrence.isEmpty()) {
            throw new RecurrenceInvalidException(RecurrenceField.INTERVAL_WEEKS, RecurrenceInvalidException.REQUIRED);
        }
        if (recurrence.isPresent() || request.dtstart() != null) {
            // The end is bounded relative to dtstart's local date, so either change re-validates the pair.
            ZoneId zone = ZoneId.of(group.getTimezone());
            Instant dtstart = Objects.requireNonNullElse(request.dtstart(), series.getDtstart());
            RruleSubset rule = recurrence.isPresent()
                    ? WeeklyRecurrences.toSubset(recurrence.value(), zone)
                    : rruleValidator.parse(series.getRrule());
            rruleValidator.validate(
                    rule, dtstart, zone, recurrence.isPresent() ? RecurrenceField.UNTIL_DATE : RecurrenceField.DTSTART);
            series.setRrule(rule.toRrule());
            series.setDtstart(dtstart);
        }
        if (request.gameDefaults() != null) {
            GameDefaults.requireMatching(series.getSportType(), request.gameDefaults());
            series.setGameDefaults(request.gameDefaults());
        }
        if (request.durationMinutes() != null) {
            requirePositive("durationMinutes", request.durationMinutes());
            series.setDurationMinutes(request.durationMinutes());
        }
        Integer previousCap = series.getMaxParticipants();
        if (request.maxParticipants() != null) {
            requirePositive("maxParticipants", request.maxParticipants());
            series.setMaxParticipants(request.maxParticipants());
        }
        if (request.name() != null) {
            series.setName(request.name());
        }
        if (request.locationName() != null) {
            series.setLocationName(request.locationName());
        }
        if (request.locationGeo() != null) {
            series.setLocationGeo(request.locationGeo());
        }

        GameSeries saved;
        try {
            saved = gameSeriesRepository.save(series);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new StaleWriteException("GameSeries", series.getId());
        }
        // Making room drains every future waitlist; lowering the cap applies by attrition (§4.6).
        if (previousCap != null && saved.getMaxParticipants() > previousCap) {
            occurrenceRsvpService.promoteUpToCapForFutureOccurrences(saved);
        }
        return saved;
    }

    @Override
    @Transactional
    public GameSeries endGameSeries(Long seriesId, PlaygroundPrincipal principal) {
        GameSeries series = requireSeries(seriesId);
        authorizeOnSeries(principal, series, PlaygroundResourceAction.END);
        // No archived-group guard: archiving already cascaded every series to ENDED.
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            return series;
        }
        series.setStatus(GameSeriesStatus.ENDED);
        return gameSeriesRepository.save(series);
    }

    @Override
    @Transactional
    public GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = lockForSkipDateChange(seriesId, PlaygroundResourceAction.ADD_SKIP_DATE, principal);
        if (series.isSkipped(date)) {
            return series;
        }
        // A materialized occurrence has a frozen list and a game on the calendar: cancel the game
        // through core instead of hiding it behind a skip date (§4.5).
        if (gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .isPresent()) {
            throw new OccurrenceAlreadyMaterializedException(seriesId, date);
        }
        series.setSkipDates(Stream.concat(Arrays.stream(series.getSkipDates()), Stream.of(date))
                .sorted()
                .toArray(LocalDate[]::new));
        GameSeries saved = gameSeriesRepository.save(series);
        occurrenceRsvpService.tombstoneOccurrence(saved, date);
        return saved;
    }

    @Override
    @Transactional
    public GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = lockForSkipDateChange(seriesId, PlaygroundResourceAction.REMOVE_SKIP_DATE, principal);
        if (!series.isSkipped(date)) {
            return series;
        }
        series.setSkipDates(Arrays.stream(series.getSkipDates())
                .filter(d -> !d.equals(date))
                .toArray(LocalDate[]::new));
        GameSeries saved = gameSeriesRepository.save(series);
        occurrenceRsvpService.untombstoneOccurrence(saved, date);
        // Standings that gained the date are derived onto it (design §5.4).
        standingRsvpService.sweepForSeries(seriesId);
        return saved;
    }

    /**
     * Authorizes, then takes the series row lock (spec §3.1) — the lock is the first one this
     * transaction acquires, so the RSVP tombstone hooks inherit the uniform series-row → rsvp-row
     * lock order and can't deadlock against materialization.
     */
    private GameSeries lockForSkipDateChange(
            Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockAsAdmin(seriesId, action, principal);
        requireActive(requireGroup(series.getGroupId()));
        return series;
    }

    private void authorizeOnSeries(PlaygroundPrincipal principal, GameSeries series, PlaygroundResourceAction action) {
        authorize(
                principal,
                series.getGroupId(),
                series.getId(),
                action,
                () -> new GameSeriesNotFoundException(series.getId()));
    }

    /**
     * Cerbos check on the {@code game_series} resource. On denial, a caller who cannot even read
     * series in the group is a non-member and gets {@code notVisible} (no enumeration — mirrors
     * {@code GroupServiceImpl.resolveByIdOrSlug}); a member gets {@link InsufficientGroupRoleException}.
     */
    private void authorize(
            PlaygroundPrincipal principal,
            Long groupId,
            Long seriesId,
            PlaygroundResourceAction action,
            Supplier<RuntimeException> notVisible) {
        PermissionResource resource = resource(groupId, seriesId);
        if (permissionContext.isAllowed(principal, resource, action)) {
            return;
        }
        if (!permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
            throw notVisible.get();
        }
        throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
    }

    private Group requireGroup(Long groupId) {
        return groupRepository.findById(groupId).orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    private GameSeries requireSeries(Long seriesId) {
        return gameSeriesRepository.findById(seriesId).orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
    }

    private static void requireActive(Group group) {
        if (group.getStatus() == GroupStatus.ARCHIVED) {
            throw new GroupArchivedException(group.getId());
        }
    }

    private static void requirePositive(String field, Integer value) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }

    static PermissionResource resource(Long groupId, Long seriesId) {
        return PermissionResource.builder()
                .kind(ResourceKinds.GAME_SERIES)
                .id(seriesId == null ? null : seriesId.toString())
                .attributes(Map.of("groupId", PermissionAttribute.stringValue(groupId.toString())))
                .build();
    }
}
