package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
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
class OccurrenceRsvpServiceImpl implements OccurrenceRsvpService {

    private static final Logger log = LoggerFactory.getLogger(OccurrenceRsvpServiceImpl.class);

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
    private final GameWriteGate gameWriteGate;
    private final GameParticipantService gameParticipantService;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final OwnerArchiveGate ownerArchiveGate;
    private final Clock clock;

    @Autowired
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
            GameWriteGate gameWriteGate,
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
                gameWriteGate,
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
            GameWriteGate gameWriteGate,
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
        this.gameWriteGate = gameWriteGate;
        this.gameParticipantService = gameParticipantService;
        this.individualParticipantRepository = individualParticipantRepository;
        this.ownerArchiveGate = ownerArchiveGate;
        this.clock = clock;
    }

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
                .findWithLockBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .orElseThrow(() -> new OccurrenceNotMaterializedException(seriesId, date));
        requireWithdrawable(seriesId, date, game);

        individualParticipantRepository.findWithLockByGame_IdOrderByIdAsc(game.getId());
        List<OccurrenceRsvp> rows = lockRows(series, date);
        OccurrenceRsvp mine = find(rows, principal.id());
        if (mine == null || !isYesOrWaitlist(mine)) {
            throw new OccurrenceRsvpNotFoundException(seriesId, date);
        }
        List<OccurrenceRsvp> promoted = withdraw(series, game, mine, rows, principal);
        return new WithdrawalResult(
                mine, promoted.isEmpty() ? null : promoted.getFirst().getUserId());
    }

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
        ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);
        List<GameSeries> seriesList = gameSeriesRepository.findByGroupIdOrderByIdAsc(groupId);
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
        withdrawFromOpenGames(seriesById, userId, now);
        for (OccurrenceRsvp row :
                rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(seriesIds, userId)) {
            GameSeries series = seriesById.get(row.getSeriesId());
            boolean liveYes = row.getTombstonedAt() == null && row.getStatus() == RsvpStatus.YES;
            rsvpRepository.delete(row);
            if (liveYes && series.getStatus() == GameSeriesStatus.ACTIVE) {
                promoteIfOpen(series, row.getLocalOccurrenceDate(), now);
            }
        }
    }

    private void withdrawFromOpenGames(Map<Long, GameSeries> seriesById, Long userId, Instant now) {
        Set<Long> seriesIds = seriesById.keySet();
        Set<Long> gameIds = rsvpRepository.findOpenGameIdsOfYesOrWaitlist(seriesIds, userId, now);
        if (gameIds.isEmpty()) {
            return;
        }
        Map<Long, Game> openGamesById = new HashMap<>();
        for (Game game : gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)) {
            if (game.getGameStatus() == GameStatus.SCHEDULED && now.isBefore(game.getStartDate())) {
                openGamesById.put(game.getId(), game);
            }
        }
        if (openGamesById.isEmpty()) {
            return;
        }
        individualParticipantRepository.findWithLockByGame_IdInOrderByIdAsc(openGamesById.keySet());
        for (OccurrenceRsvp row :
                rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(seriesIds, userId)) {
            Game game = openGamesById.get(row.getResolvedToGameId());
            if (game == null || !isYesOrWaitlist(row)) {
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
        if (occurrences.isEmpty() || principal == null) {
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

    private GameSeries lockOpenOccurrence(Long seriesId, LocalDate date, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockAsActiveMember(seriesId, PlaygroundResourceAction.RSVP, principal);
        if (series.getStatus() == GameSeriesStatus.ENDED) {
            throw new GameSeriesEndedException(seriesId);
        }
        if (series.isSkipped(date)) {
            throw new OccurrenceSkippedException(seriesId, date);
        }
        if (!occurrenceCalculator.isOccurrence(series, date)) {
            throw new InvalidOccurrenceDateException(seriesId, date);
        }
        Instant start = occurrenceCalculator.startInstant(series, timezone(series), date);
        if (!clock.instant().isBefore(start)) {
            throw new OccurrenceAlreadyStartedException(seriesId, date, start);
        }
        if (gameRepository
                .findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, date)
                .isPresent()) {
            throw new OccurrenceAlreadyMaterializedException(seriesId, date);
        }
        return series;
    }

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
        if (participation == ParticipationType.INDIVIDUAL && !promoted.isEmpty()) {
            LockedGame locked = gameWriteGate.lockForWrite(game.getId()).orElseThrow();
            for (OccurrenceRsvp party : promoted) {
                addPromotedParty(locked, party);
            }
        }
        log.debug("User {} withdrew from game {} ({} promoted)", row.getUserId(), game.getId(), promoted.size());
        return promoted;
    }

    private void addPromotedParty(LockedGame locked, OccurrenceRsvp party) {
        PlaygroundPrincipal system = SecurityUtil.getSystemUser();
        if (individualParticipantRepository
                .findByGame_IdAndUserId(locked.game().getId(), party.getUserId())
                .isEmpty()) {
            gameParticipantService.createIndividualParticipant(locked, party.getUserId(), system);
        }
        if (party.getGuestName() != null) {
            party.setPromotedGuestParticipantId(gameParticipantService
                    .createGuestParticipant(locked, party.getGuestName(), party.getUserId(), GuestSource.RSVP, system)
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
        if (stripped.isEmpty() || stripped.length() > GuestParticipant.MAX_DISPLAY_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "guestName must be 1-" + GuestParticipant.MAX_DISPLAY_NAME_LENGTH + " characters");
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
