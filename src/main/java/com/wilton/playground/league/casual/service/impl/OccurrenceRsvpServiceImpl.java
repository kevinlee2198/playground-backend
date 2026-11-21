package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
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
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpRequest;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpResult;
import com.wilton.playground.league.casual.service.dto.WithdrawalResult;
import com.wilton.playground.league.exception.GameNotScheduledException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.OccurrenceAlreadyStartedException;
import com.wilton.playground.league.exception.OccurrenceNotMaterializedException;
import com.wilton.playground.league.exception.OccurrenceRsvpNotFoundException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.domain.PlaygroundUser;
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
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OccurrenceRsvpServiceImpl implements OccurrenceRsvpService {

    private static final Logger log = LoggerFactory.getLogger(OccurrenceRsvpServiceImpl.class);

    static final int MAX_GUEST_NAME_LENGTH = 100;

    /** Non-waitlisted rows by when their current answer was given, then the queue in order. */
    private static final Comparator<OccurrenceRsvp> DISPLAY_ORDER = Comparator.comparing(
                    OccurrenceRsvp::getWaitlistedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(OccurrenceRsvp::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(OccurrenceRsvp::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final OccurrenceRsvpRepository rsvpRepository;
    private final StandingRsvpRepository standingRsvpRepository;
    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final SeriesAccess seriesAccess;
    private final OccurrenceWaitlist waitlist;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final GameRepository gameRepository;
    private final GameMetadataService gameMetadataService;
    private final GameParticipantService gameParticipantService;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final OwnerArchiveGate ownerArchiveGate;
    private final Clock clock;

    @Autowired
    public OccurrenceRsvpServiceImpl(
            OccurrenceRsvpRepository rsvpRepository,
            StandingRsvpRepository standingRsvpRepository,
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            SeriesAccess seriesAccess,
            OccurrenceWaitlist waitlist,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameRepository gameRepository,
            GameMetadataService gameMetadataService,
            GameParticipantService gameParticipantService,
            IndividualParticipantRepository individualParticipantRepository,
            OwnerArchiveGate ownerArchiveGate) {
        this(
                rsvpRepository,
                standingRsvpRepository,
                gameSeriesRepository,
                groupRepository,
                seriesAccess,
                waitlist,
                occurrenceCalculator,
                gameRepository,
                gameMetadataService,
                gameParticipantService,
                individualParticipantRepository,
                ownerArchiveGate,
                Clock.systemUTC());
    }

    OccurrenceRsvpServiceImpl(
            OccurrenceRsvpRepository rsvpRepository,
            StandingRsvpRepository standingRsvpRepository,
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            SeriesAccess seriesAccess,
            OccurrenceWaitlist waitlist,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameRepository gameRepository,
            GameMetadataService gameMetadataService,
            GameParticipantService gameParticipantService,
            IndividualParticipantRepository individualParticipantRepository,
            OwnerArchiveGate ownerArchiveGate,
            Clock clock) {
        this.rsvpRepository = rsvpRepository;
        this.standingRsvpRepository = standingRsvpRepository;
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.seriesAccess = seriesAccess;
        this.waitlist = waitlist;
        this.occurrenceCalculator = occurrenceCalculator;
        this.gameRepository = gameRepository;
        this.gameMetadataService = gameMetadataService;
        this.gameParticipantService = gameParticipantService;
        this.individualParticipantRepository = individualParticipantRepository;
        this.ownerArchiveGate = ownerArchiveGate;
        this.clock = clock;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @Override
    @Transactional
    public UpsertOccurrenceRsvpResult upsertOccurrenceRsvp(
            UpsertOccurrenceRsvpRequest request, PlaygroundPrincipal principal) {
        String guestName = normalizeGuestName(request.guestName(), request.answer());
        LocalDate date = request.occurrenceDate();
        GameSeries series = lockOpenOccurrence(request.seriesId(), date, principal);

        List<OccurrenceRsvp> rows = lockRows(series, date);
        OccurrenceRsvp mine = find(rows, principal.id());
        if (mine == null) {
            mine = newRow(series, date, principal.id());
            rows.add(mine);
        }
        boolean partyGrew = OccurrenceWaitlist.partySize(mine) == 1 && guestName != null;
        mine.setGuestName(guestName);
        RsvpStatus target = resolveTarget(series, rows, mine, request.answer(), partyGrew);
        Instant now = clock.instant();
        mine.changeStatus(target, now);
        mine.setSource(RsvpSource.EXPLICIT);
        mine = rsvpRepository.save(mine);
        // Unconditional: leaving YES or dropping a guest both free room, and it is a no-op without any.
        waitlist.promoteUpToCap(series, date, rows, null, now);
        log.debug("RSVP {} on series {} {} by user {}", target, series.getId(), date, principal.id());
        return new UpsertOccurrenceRsvpResult(
                mine, request.answer() == RsvpStatus.YES && target == RsvpStatus.WAITLIST);
    }

    @Override
    @Transactional
    public OccurrenceRsvp removeOccurrenceRsvp(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = lockOpenOccurrence(seriesId, date, principal);
        List<OccurrenceRsvp> rows = lockRows(series, date);
        OccurrenceRsvp mine = find(rows, principal.id());
        if (mine == null) {
            return null;
        }
        Instant now = clock.instant();
        StandingRsvp standing = standingRsvpRepository
                .findBySeriesIdAndUserId(seriesId, principal.id())
                .filter(s -> s.getStartsFromDate() == null || !date.isBefore(s.getStartsFromDate()))
                .orElse(null);
        if (standing != null) {
            // "Clear my answer" under a standing RSVP means "back to my default": the sweep would
            // re-create the row anyway, so a non-responder state could not be honored (§4.2).
            mine.setGuestName(null);
            mine.changeStatus(resolveTarget(series, rows, mine, standing.getDefaultStatus(), false), now);
            mine.setSource(RsvpSource.STANDING_DERIVED);
        } else {
            rows.remove(mine);
            rsvpRepository.delete(mine);
        }
        waitlist.promoteUpToCap(series, date, rows, null, now);
        return standing == null ? null : mine;
    }

    @Override
    @Transactional
    public WithdrawalResult withdrawFromOccurrence(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockAsActiveMemberOfActiveGroup(
                seriesId, PlaygroundResourceAction.WITHDRAW_RSVP, principal);
        Game game = gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .orElseThrow(() -> new OccurrenceNotMaterializedException(seriesId, date));
        requireWithdrawable(seriesId, date, game);

        List<OccurrenceRsvp> rows = lockRows(series, date);
        OccurrenceRsvp mine = find(rows, principal.id());
        if (mine == null || !isYesOrWaitlist(mine)) {
            throw new OccurrenceRsvpNotFoundException(seriesId, date);
        }
        List<OccurrenceRsvp> promoted = withdraw(series, game, mine, rows, principal);
        return new WithdrawalResult(
                mine, promoted.isEmpty() ? null : promoted.getFirst().getUserId());
    }

    // ============================================================================
    // Hooks (caller holds the series lock)
    // ============================================================================

    @Override
    @Transactional
    public void tombstoneOccurrence(GameSeries series, LocalDate date) {
        rsvpRepository.tombstone(series.getId(), date, clock.instant());
    }

    @Override
    @Transactional
    public void untombstoneOccurrence(GameSeries series, LocalDate date) {
        Instant now = clock.instant();
        rsvpRepository.untombstone(series.getId(), date);
        // The cap may have been raised while the date was skipped; cap-raise skips tombstoned rows.
        promoteIfOpen(series, date, now);
    }

    @Override
    @Transactional
    public void promoteUpToCapForFutureOccurrences(GameSeries series) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(timezone(series))));
        Set<LocalDate> dates = new TreeSet<>();
        for (OccurrenceRsvp row : rsvpRepository
                .findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(
                        series.getId(), RsvpStatus.WAITLIST, today)) {
            dates.add(row.getLocalOccurrenceDate());
        }
        Instant now = clock.instant();
        for (LocalDate date : dates) {
            promoteIfOpen(series, date, now);
        }
    }

    @Override
    @Transactional
    public void dropRsvpsForDepartedMember(Long groupId, Long userId) {
        // Lock only, never refuse: leaving and removing members stay open on an archived group (PM decision 2).
        // Taken before the series locks, because withdraw below reaches core game writes that lock the group too.
        ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);
        List<GameSeries> seriesList =
                gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(groupId, GameSeriesStatus.ACTIVE);
        if (seriesList.isEmpty()) {
            return;
        }
        Map<Long, GameSeries> seriesById = new HashMap<>();
        for (GameSeries series : seriesList) {
            seriesById.put(series.getId(), series);
        }
        Set<Long> seriesIds = seriesById.keySet();
        standingRsvpRepository.deleteAll(standingRsvpRepository.findBySeriesIdInAndUserId(seriesIds, userId));

        Instant now = clock.instant();
        // Unresolved rows go — tombstoned ones too, or an un-skip would bring a departed YES back.
        for (OccurrenceRsvp row :
                rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(seriesIds, userId)) {
            GameSeries series = seriesById.get(row.getSeriesId());
            boolean liveYes = row.getTombstonedAt() == null && row.getStatus() == RsvpStatus.YES;
            rsvpRepository.delete(row);
            if (liveYes) {
                promoteIfOpen(series, row.getLocalOccurrenceDate(), now);
            }
        }
        // Frozen rows on games not yet played: withdraw, so the slot and the roster are freed.
        List<OccurrenceRsvp> frozen =
                rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(seriesIds, userId).stream()
                        .filter(OccurrenceRsvpServiceImpl::isYesOrWaitlist)
                        .toList();
        Map<Long, Game> gamesById = new HashMap<>();
        if (!frozen.isEmpty()) {
            for (Game game : gameRepository.findAllById(
                    frozen.stream().map(OccurrenceRsvp::getResolvedToGameId).toList())) {
                gamesById.put(game.getId(), game);
            }
        }
        for (OccurrenceRsvp row : frozen) {
            Game game = gamesById.get(row.getResolvedToGameId());
            if (game == null || game.getGameStatus() != GameStatus.SCHEDULED || !now.isBefore(game.getStartDate())) {
                continue;
            }
            GameSeries series = seriesById.get(row.getSeriesId());
            List<OccurrenceRsvp> rows = lockRows(series, row.getLocalOccurrenceDate());
            OccurrenceRsvp locked = find(rows, userId);
            if (locked != null) {
                withdraw(series, game, locked, rows, SecurityUtil.getSystemUser());
            }
        }
    }

    // ============================================================================
    // Reads
    // ============================================================================

    @Override
    @Transactional(readOnly = true)
    public Map<SeriesDate, List<OccurrenceRsvp>> findForOccurrences(Collection<SeriesDate> occurrences) {
        Map<SeriesDate, List<OccurrenceRsvp>> result = new HashMap<>();
        if (occurrences.isEmpty()) {
            return result;
        }
        for (SeriesDate key : occurrences) {
            result.put(key, new ArrayList<>());
        }
        for (OccurrenceRsvp row : rsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
                seriesIds(occurrences), dates(occurrences))) {
            List<OccurrenceRsvp> bucket = result.get(new SeriesDate(row.getSeriesId(), row.getLocalOccurrenceDate()));
            if (bucket != null) {
                bucket.add(row);
            }
        }
        result.values().forEach(bucket -> bucket.sort(DISPLAY_ORDER));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<SeriesDate, OccurrenceRsvp> findMineForOccurrences(
            Collection<SeriesDate> occurrences, PlaygroundPrincipal principal) {
        Map<SeriesDate, OccurrenceRsvp> result = new HashMap<>();
        if (occurrences.isEmpty() || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return result;
        }
        for (OccurrenceRsvp row : rsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(
                seriesIds(occurrences), dates(occurrences), principal.id())) {
            SeriesDate key = new SeriesDate(row.getSeriesId(), row.getLocalOccurrenceDate());
            if (occurrences.contains(key)) {
                result.put(key, row);
            }
        }
        return result;
    }

    // ============================================================================
    // Internals
    // ============================================================================

    /** Member access + series lock + membership re-check → ENDED / skipped / invalid / started / materialized. */
    private GameSeries lockOpenOccurrence(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockAsActiveMember(seriesId, PlaygroundResourceAction.RSVP, principal);
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            throw new GameSeriesEndedException(seriesId);
        }
        String timezone = timezone(series);
        if (series.isSkipped(date)) {
            throw new OccurrenceSkippedException(seriesId, date);
        }
        if (!occurrenceCalculator.isOccurrence(series, timezone, date)) {
            throw new InvalidOccurrenceDateException(seriesId, date);
        }
        Instant start = occurrenceCalculator.startInstant(series, timezone, date);
        if (!clock.instant().isBefore(start)) {
            throw new OccurrenceAlreadyStartedException(seriesId, date, start);
        }
        // After the series lock, so a concurrent materializer cannot slip between probe and write.
        if (gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .isPresent()) {
            throw new OccurrenceAlreadyMaterializedException(seriesId, date);
        }
        return series;
    }

    /**
     * A YES is capped, with two exceptions: a repeated YES while waitlisted keeps its queue position
     * rather than re-evaluating, and a held YES keeps its slot unless the party grew — otherwise a
     * lowered cap would demote members who re-tap YES (no demotion, §2.5).
     */
    private RsvpStatus resolveTarget(
            GameSeries series, List<OccurrenceRsvp> rows, OccurrenceRsvp row, RsvpStatus answer, boolean partyGrew) {
        if (answer != RsvpStatus.YES) {
            return answer;
        }
        if (row.getStatus() == RsvpStatus.WAITLIST || (row.getStatus() == RsvpStatus.YES && !partyGrew)) {
            return row.getStatus();
        }
        return waitlist.effectiveYes(series, rows, row);
    }

    /** Promotions only matter for occurrences that have not started (§3.7). */
    private void promoteIfOpen(GameSeries series, LocalDate date, Instant now) {
        if (now.isBefore(occurrenceCalculator.startInstant(series, timezone(series), date))) {
            waitlist.promoteUpToCap(series, date, lockRows(series, date), null, now);
        }
    }

    private void requireWithdrawable(Long seriesId, LocalDate date, Game game) {
        if (game.getGameStatus() != GameStatus.SCHEDULED) {
            throw new GameNotScheduledException(game.getId(), game.getGameStatus());
        }
        if (!clock.instant().isBefore(game.getStartDate())) {
            throw new OccurrenceAlreadyStartedException(seriesId, date, game.getStartDate());
        }
    }

    /**
     * YES/WAITLIST → NO with EXPLICIT source; drains the waitlist; on singles games the caller's
     * party leaves the roster and promoted parties join it (as the system user — the caller is not
     * the game owner); on team games the caller leaves their team instance (§4.3 step 5).
     */
    private List<OccurrenceRsvp> withdraw(
            GameSeries series, Game game, OccurrenceRsvp row, List<OccurrenceRsvp> rows, PlaygroundPrincipal actor) {
        boolean wasYes = row.getStatus() == RsvpStatus.YES;
        Instant now = clock.instant();
        row.changeStatus(RsvpStatus.NO, now);
        row.setSource(RsvpSource.EXPLICIT);
        ParticipationType participation =
                gameMetadataService.getGameMetadata(game).getParticipationType();
        if (participation == ParticipationType.INDIVIDUAL) {
            individualParticipantRepository
                    .findByGame_IdAndUserId(game.getId(), row.getUserId())
                    .ifPresent(p -> gameParticipantService.deleteIndividualParticipant(p.getId(), actor));
            if (row.getPromotedGuestParticipantId() != null) {
                gameParticipantService.deleteIndividualParticipant(
                        row.getPromotedGuestParticipantId(), SecurityUtil.getSystemUser());
                row.setPromotedGuestParticipantId(null);
            }
        } else {
            removeFromTeams(game, row.getUserId(), actor);
        }
        List<OccurrenceRsvp> promoted = wasYes
                ? waitlist.promoteUpToCap(series, row.getLocalOccurrenceDate(), rows, game.getId(), now)
                : List.of();
        if (participation == ParticipationType.INDIVIDUAL) {
            for (OccurrenceRsvp party : promoted) {
                addPromotedParty(game, party);
            }
        }
        log.debug("User {} withdrew from game {} ({} promoted)", row.getUserId(), game.getId(), promoted.size());
        return promoted;
    }

    private void addPromotedParty(Game game, OccurrenceRsvp party) {
        PlaygroundPrincipal system = SecurityUtil.getSystemUser();
        // Already added through core (individual_participant_game_user_uq would otherwise roll us back).
        if (individualParticipantRepository
                .findByGame_IdAndUserId(game.getId(), party.getUserId())
                .isEmpty()) {
            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(game.getId());
            request.setUserId(party.getUserId());
            gameParticipantService.createIndividualParticipant(request, system);
        }
        if (party.getGuestName() != null) {
            party.setPromotedGuestParticipantId(gameParticipantService
                    .createGuestParticipant(game.getId(), party.getGuestName(), party.getUserId(), system)
                    .getId());
        }
    }

    private void removeFromTeams(Game game, Long userId, PlaygroundPrincipal actor) {
        Set<Long> teamIds = new HashSet<>();
        for (TeamInstance team :
                gameParticipantService.getTeamInstancesByGameId(game.getId(), Scrollable.unbounded(), actor)) {
            teamIds.add(team.getId());
        }
        if (teamIds.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, List<PlaygroundUser>> roster :
                gameParticipantService.getRosterInTeamInstances(teamIds, actor).entrySet()) {
            if (roster.getValue().stream().anyMatch(user -> userId.equals(user.getId()))) {
                gameParticipantService.removeUserFromTeamInstance(roster.getKey(), userId, actor);
            }
        }
    }

    private List<OccurrenceRsvp> lockRows(GameSeries series, LocalDate date) {
        return new ArrayList<>(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(series.getId(), date));
    }

    private static OccurrenceRsvp find(List<OccurrenceRsvp> rows, Long userId) {
        return rows.stream()
                .filter(r -> userId.equals(r.getUserId()))
                .findFirst()
                .orElse(null);
    }

    private static boolean isYesOrWaitlist(OccurrenceRsvp row) {
        return row.getStatus() == RsvpStatus.YES || row.getStatus() == RsvpStatus.WAITLIST;
    }

    private static OccurrenceRsvp newRow(GameSeries series, LocalDate date, Long userId) {
        OccurrenceRsvp row = new OccurrenceRsvp();
        row.setSeriesId(series.getId());
        row.setLocalOccurrenceDate(date);
        row.setUserId(userId);
        return row;
    }

    private String timezone(GameSeries series) {
        return groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()))
                .getTimezone();
    }

    static String normalizeGuestName(String guestName, RsvpStatus answer) {
        if (answer == RsvpStatus.WAITLIST) {
            throw new IllegalArgumentException("answer must be YES, NO or MAYBE");
        }
        if (guestName == null) {
            return null;
        }
        String stripped = guestName.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_GUEST_NAME_LENGTH) {
            throw new IllegalArgumentException("guestName must be 1-" + MAX_GUEST_NAME_LENGTH + " characters");
        }
        if (answer != RsvpStatus.YES) {
            throw new IllegalArgumentException("guestName is only allowed with a YES answer");
        }
        return stripped;
    }

    private static Set<Long> seriesIds(Collection<SeriesDate> occurrences) {
        Set<Long> ids = new HashSet<>();
        for (SeriesDate key : occurrences) {
            ids.add(key.seriesId());
        }
        return ids;
    }

    private static Set<LocalDate> dates(Collection<SeriesDate> occurrences) {
        Set<LocalDate> dates = new HashSet<>();
        for (SeriesDate key : occurrences) {
            dates.add(key.date());
        }
        return dates;
    }
}
