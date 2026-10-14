package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.repository.StandingRsvpRepository;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StandingRsvpServiceImpl implements StandingRsvpService {

    private static final Logger log = LoggerFactory.getLogger(StandingRsvpServiceImpl.class);

    /** Standings are derived this far ahead (requirements §3.15). */
    static final int SWEEP_WINDOW_DAYS = 14;

    private final StandingRsvpRepository standingRsvpRepository;
    private final OccurrenceRsvpRepository rsvpRepository;
    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final GameRepository gameRepository;
    private final SeriesAccess seriesAccess;
    private final OccurrenceWaitlist waitlist;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final Clock clock;

    @Autowired
    public StandingRsvpServiceImpl(
            StandingRsvpRepository standingRsvpRepository,
            OccurrenceRsvpRepository rsvpRepository,
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            GameRepository gameRepository,
            SeriesAccess seriesAccess,
            OccurrenceWaitlist waitlist,
            SeriesOccurrenceCalculator occurrenceCalculator) {
        this(
                standingRsvpRepository,
                rsvpRepository,
                gameSeriesRepository,
                groupRepository,
                gameRepository,
                seriesAccess,
                waitlist,
                occurrenceCalculator,
                Clock.systemUTC());
    }

    StandingRsvpServiceImpl(
            StandingRsvpRepository standingRsvpRepository,
            OccurrenceRsvpRepository rsvpRepository,
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            GameRepository gameRepository,
            SeriesAccess seriesAccess,
            OccurrenceWaitlist waitlist,
            SeriesOccurrenceCalculator occurrenceCalculator,
            Clock clock) {
        this.standingRsvpRepository = standingRsvpRepository;
        this.rsvpRepository = rsvpRepository;
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.gameRepository = gameRepository;
        this.seriesAccess = seriesAccess;
        this.waitlist = waitlist;
        this.occurrenceCalculator = occurrenceCalculator;
        this.clock = clock;
    }

    @Override
    @Transactional
    public StandingRsvp upsertStandingRsvp(UpsertStandingRsvpRequest request, PlaygroundPrincipal principal) {
        if (request.defaultStatus() == RsvpStatus.WAITLIST) {
            throw new IllegalArgumentException("defaultStatus must be YES, NO or MAYBE");
        }
        GameSeries series =
                seriesAccess.lockAsActiveMember(request.seriesId(), PlaygroundResourceAction.STANDING_RSVP, principal);
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            throw new GameSeriesEndedException(series.getId());
        }
        LocalDate today = today(series);
        StandingRsvp standing = standingRsvpRepository
                .findBySeriesIdAndUserId(series.getId(), principal.id())
                .orElse(null);
        if (standing == null) {
            standing = new StandingRsvp();
            standing.setSeriesId(series.getId());
            standing.setUserId(principal.id());
        } else if (standing.getDefaultStatus() != request.defaultStatus()
                || !Objects.equals(standing.getStartsFromDate(), request.startsFromDate())) {
            reconcile(series, standing.getUserId(), today, request.defaultStatus(), request.startsFromDate());
        }
        standing.setDefaultStatus(request.defaultStatus());
        standing.setStartsFromDate(request.startsFromDate());
        standing = standingRsvpRepository.save(standing);
        // Only the caller's rows change; other members' derived rows are untouched by this edit.
        applyStanding(series, standing, window(series, today), clock.instant());
        log.debug("Standing RSVP {} on series {} for user {}", request.defaultStatus(), series.getId(), principal.id());
        return standing;
    }

    @Override
    @Transactional
    public boolean removeStandingRsvp(Long seriesId, PlaygroundPrincipal principal) {
        GameSeries series =
                seriesAccess.lockAsActiveMember(seriesId, PlaygroundResourceAction.STANDING_RSVP, principal);
        StandingRsvp standing = standingRsvpRepository
                .findBySeriesIdAndUserId(seriesId, principal.id())
                .orElse(null);
        if (standing == null) {
            return false;
        }
        if (series.getStatus() == GameSeriesStatus.ACTIVE) {
            // ENDED series keep their occurrence rows read-only (requirements §3.9).
            reconcile(series, principal.id(), today(series), null, null);
        }
        standingRsvpRepository.delete(standing);
        return true;
    }

    @Override
    @Transactional
    public void sweepForSeries(Long seriesId) {
        GameSeries series = gameSeriesRepository
                .findByIdForUpdate(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            return;
        }
        // Id order makes who gets the last slot deterministic when several standings are derived at once.
        List<StandingRsvp> standings = standingRsvpRepository.findBySeriesId(seriesId).stream()
                .sorted(Comparator.comparing(StandingRsvp::getId))
                .toList();
        if (standings.isEmpty()) {
            return;
        }
        Window window = window(series, today(series));
        Instant now = clock.instant();
        for (StandingRsvp standing : standings) {
            applyStanding(series, standing, window, now);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, StandingRsvp> findMineForSeries(Collection<Long> seriesIds, PlaygroundPrincipal principal) {
        Map<Long, StandingRsvp> result = new HashMap<>();
        if (seriesIds.isEmpty() || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return result;
        }
        for (StandingRsvp standing : standingRsvpRepository.findBySeriesIdInAndUserId(seriesIds, principal.id())) {
            result.put(standing.getSeriesId(), standing);
        }
        return result;
    }

    // ============================================================================
    // Internals
    // ============================================================================

    /** The next two weeks of derivable occurrences and every row already on them, loaded once per sweep. */
    private record Window(List<LocalDate> dates, Map<LocalDate, List<OccurrenceRsvp>> rowsByDate) {

        boolean hasRow(LocalDate date, Long userId) {
            return rowsByDate.getOrDefault(date, List.of()).stream().anyMatch(r -> userId.equals(r.getUserId()));
        }

        List<OccurrenceRsvp> liveRows(LocalDate date) {
            return rowsByDate.computeIfAbsent(date, _ -> new ArrayList<>());
        }
    }

    private Window window(GameSeries series, LocalDate today) {
        String timezone = timezone(series);
        List<LocalDate> candidates =
                occurrenceCalculator.occurrenceDates(series, timezone, today, today.plusDays(SWEEP_WINDOW_DAYS));
        Set<LocalDate> materialized = new HashSet<>();
        if (!candidates.isEmpty()) {
            for (Game game : gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(series.getId(), candidates)) {
                materialized.add(game.getSourceOccurrenceDate());
            }
        }
        List<LocalDate> dates = candidates.stream()
                .filter(date -> !series.isSkipped(date) && !materialized.contains(date))
                .toList();
        Map<LocalDate, List<OccurrenceRsvp>> rowsByDate = new HashMap<>();
        if (!dates.isEmpty()) {
            for (OccurrenceRsvp row : rsvpRepository.findBySeriesIdAndLocalOccurrenceDateIn(series.getId(), dates)) {
                rowsByDate
                        .computeIfAbsent(row.getLocalOccurrenceDate(), _ -> new ArrayList<>())
                        .add(row);
            }
        }
        return new Window(dates, rowsByDate);
    }

    /**
     * Creates a {@code STANDING_DERIVED} row on every window date the member has not answered at all
     * (a tombstoned row counts as answered: it returns on un-skip with its history). A standing YES
     * at cap waitlists. Existing rows of either source are never touched.
     */
    private void applyStanding(GameSeries series, StandingRsvp standing, Window window, Instant now) {
        for (LocalDate date : window.dates()) {
            if (standing.getStartsFromDate() != null && date.isBefore(standing.getStartsFromDate())) {
                continue;
            }
            if (window.hasRow(date, standing.getUserId())) {
                continue;
            }
            OccurrenceRsvp row = new OccurrenceRsvp();
            row.setSeriesId(series.getId());
            row.setLocalOccurrenceDate(date);
            row.setUserId(standing.getUserId());
            row.setSource(RsvpSource.STANDING_DERIVED);
            List<OccurrenceRsvp> liveRows = window.liveRows(date);
            RsvpStatus target = standing.getDefaultStatus() == RsvpStatus.YES
                    ? waitlist.effectiveYes(series, liveRows, row)
                    : standing.getDefaultStatus();
            row.changeStatus(target, now);
            liveRows.add(rsvpRepository.save(row));
        }
    }

    /**
     * Diffs the member's future, unresolved, live derived rows against a new default (§2.6): rows
     * before the new start — or all of them on removal ({@code newDefault == null}) — are deleted;
     * rows already satisfying the default are kept (a {@code startsFromDate}-only edit never costs
     * a held YES or a queue position); the rest transition under the cap. Any row leaving YES
     * drains the waitlist. EXPLICIT rows are never touched.
     */
    private void reconcile(GameSeries series, Long userId, LocalDate today, RsvpStatus newDefault, LocalDate newStart) {
        List<OccurrenceRsvp> derived = rsvpRepository.findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(
                series.getId(), userId, RsvpSource.STANDING_DERIVED);
        // Tombstoned derived rows go too: un-skip would otherwise restore an answer the old standing
        // gave, and the sweep then skips the date because a row exists. They are re-derived on un-skip.
        for (OccurrenceRsvp row : derived) {
            if (row.getTombstonedAt() != null) {
                rsvpRepository.delete(row);
            }
        }
        List<OccurrenceRsvp> live = derived.stream()
                .filter(row -> row.getTombstonedAt() == null
                        && !row.getLocalOccurrenceDate().isBefore(today))
                .sorted(Comparator.comparing(OccurrenceRsvp::getLocalOccurrenceDate))
                .toList();
        Instant now = clock.instant();
        for (OccurrenceRsvp row : live) {
            LocalDate date = row.getLocalOccurrenceDate();
            boolean wasYes = row.getStatus() == RsvpStatus.YES;
            List<OccurrenceRsvp> rows =
                    new ArrayList<>(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(series.getId(), date));
            if (newDefault == null || (newStart != null && date.isBefore(newStart))) {
                rows.removeIf(r -> r.getId().equals(row.getId()));
                rsvpRepository.delete(row);
            } else if (satisfies(row.getStatus(), newDefault)) {
                continue;
            } else {
                OccurrenceRsvp locked = rows.stream()
                        .filter(r -> r.getId().equals(row.getId()))
                        .findFirst()
                        .orElse(row);
                RsvpStatus target =
                        newDefault == RsvpStatus.YES ? waitlist.effectiveYes(series, rows, locked) : newDefault;
                locked.changeStatus(target, now);
            }
            if (wasYes) {
                waitlist.promoteUpToCap(series, date, rows, null, now);
            }
        }
    }

    private static boolean satisfies(RsvpStatus status, RsvpStatus newDefault) {
        return status == newDefault || (newDefault == RsvpStatus.YES && status == RsvpStatus.WAITLIST);
    }

    private LocalDate today(GameSeries series) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone(series))));
    }

    private String timezone(GameSeries series) {
        return groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()))
                .getTimezone();
    }
}
