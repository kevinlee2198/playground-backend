package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceOutsideMaterializationWindowException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameFromSeriesServiceImpl implements GameFromSeriesService {

    private static final Logger log = LoggerFactory.getLogger(GameFromSeriesServiceImpl.class);

    /**
     * Occurrences are materializable from {@code today − 7d} to {@code today + 7d} in the group's
     * timezone (PM decision, spec §3.3): RSVPs freeze at materialization, so far-future opens would
     * stop RSVP accrual early, while a week back lets members record a game that already happened.
     */
    static final int MATERIALIZATION_WINDOW_DAYS = 7;

    private final GameSeriesRepository gameSeriesRepository;
    private final GroupRepository groupRepository;
    private final LeaguePermissionContext permissionContext;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final GameRepository gameRepository;
    private final OccurrenceRsvpRepository occurrenceRsvpRepository;
    private final Clock clock;

    @Autowired
    public GameFromSeriesServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            OccurrenceRsvpRepository occurrenceRsvpRepository) {
        this(
                gameSeriesRepository,
                groupRepository,
                permissionContext,
                occurrenceCalculator,
                gameService,
                gameParticipantService,
                gameRepository,
                occurrenceRsvpRepository,
                Clock.systemUTC());
    }

    GameFromSeriesServiceImpl(
            GameSeriesRepository gameSeriesRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            OccurrenceRsvpRepository occurrenceRsvpRepository,
            Clock clock) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.groupRepository = groupRepository;
        this.permissionContext = permissionContext;
        this.occurrenceCalculator = occurrenceCalculator;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.occurrenceRsvpRepository = occurrenceRsvpRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public MaterializationResult createGameFromSeriesOccurrence(
            Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal) {
        // Authorize on an unlocked read before any state is revealed or a lock is held across the
        // Cerbos round-trip (§3.1). Every group member may materialize, so a denial means a
        // non-member — answered as not-found to avoid series-id enumeration.
        GameSeries unlocked =
                gameSeriesRepository.findById(seriesId).orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
        if (!permissionContext.isAllowed(
                principal,
                GameSeriesServiceImpl.resource(unlocked.getGroupId(), seriesId),
                PlaygroundResourceAction.MATERIALIZE)) {
            throw new GameSeriesNotFoundException(seriesId);
        }

        // Concurrent materializers serialize on the series row; the loser finds the winner's game
        // below. No constraint-violation catch: every writer of game.source_series_id takes this
        // lock, so game_series_occurrence_uidx is a backstop only (§3.4).
        GameSeries series = gameSeriesRepository
                .findByIdForUpdate(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
        if (series.getStatus() != GameSeriesStatus.ACTIVE) {
            throw new GameSeriesEndedException(seriesId);
        }
        Group group = groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()));
        requireMaterializable(series, group, occurrenceDate);

        Optional<Game> existing = gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, occurrenceDate);
        if (existing.isPresent()) {
            return new MaterializationResult(existing.get(), false);
        }

        Game game = gameService.createGame(toCreateGameRequest(series, group, occurrenceDate), principal);
        // Core rejects IndividualParticipant rows on TEAM-participation games, so TEAM series
        // materialize participant-less; teams form game-day and who's-coming stays on the frozen
        // RSVPs (§3.6).
        if (series.getGameDefaults().participationType() == ParticipationType.INDIVIDUAL) {
            promoteYesRsvps(seriesId, occurrenceDate, game, principal);
        }
        occurrenceRsvpRepository.markResolvedToGame(seriesId, occurrenceDate, game.getId());
        log.debug("GameSeries {} occurrence {} materialized as game {}", seriesId, occurrenceDate, game.getId());
        return new MaterializationResult(game, true);
    }

    private void requireMaterializable(GameSeries series, Group group, LocalDate occurrenceDate) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(group.getTimezone())));
        LocalDate earliest = today.minusDays(MATERIALIZATION_WINDOW_DAYS);
        LocalDate latest = today.plusDays(MATERIALIZATION_WINDOW_DAYS);
        if (occurrenceDate.isBefore(earliest) || occurrenceDate.isAfter(latest)) {
            throw new OccurrenceOutsideMaterializationWindowException(series.getId(), occurrenceDate, earliest, latest);
        }
        if (Arrays.asList(series.getSkipDates()).contains(occurrenceDate)) {
            throw new OccurrenceSkippedException(series.getId(), occurrenceDate);
        }
        if (!occurrenceCalculator.isOccurrence(series, group.getTimezone(), occurrenceDate)) {
            throw new InvalidOccurrenceDateException(series.getId(), occurrenceDate);
        }
    }

    /**
     * Location stays null: the series has no address and core {@code Location} requires one, so
     * clients read the venue through {@code Game.sourceSeries} (§4.3 step 7).
     */
    private CreateGameRequest toCreateGameRequest(GameSeries series, Group group, LocalDate occurrenceDate) {
        CreateGameRequest request = new CreateGameRequest();
        request.setStartDate(occurrenceCalculator.startInstant(series, group.getTimezone(), occurrenceDate));
        request.setEndDate(occurrenceCalculator.endInstant(series, group.getTimezone(), occurrenceDate));
        request.setSportType(series.getSportType());
        request.setVisibility(GameVisibility.PRIVATE);
        request.setGroupId(group.getId());
        request.setSourceSeriesId(series.getId());
        request.setSourceOccurrenceDate(occurrenceDate);
        request.setMetadata(series.getGameDefaults().toGameMetadataRequest());
        return request;
    }

    /** The materializer just became game owner, which {@code individual-participant.create} allows. */
    private void promoteYesRsvps(Long seriesId, LocalDate occurrenceDate, Game game, PlaygroundPrincipal principal) {
        for (OccurrenceRsvp rsvp :
                occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                        seriesId, occurrenceDate, RsvpStatus.YES)) {
            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(game.getId());
            request.setUserId(rsvp.getUserId());
            gameParticipantService.createIndividualParticipant(request, principal);
            if (rsvp.getGuestName() != null) {
                gameParticipantService.createGuestParticipant(game.getId(), rsvp.getGuestName(), principal);
            }
        }
    }
}
