package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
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
    private final GroupRepository groupRepository;
    private final SeriesOccurrenceCalculator occurrenceCalculator;
    private final GameService gameService;
    private final GameWriteGate gameWriteGate;
    private final GameParticipantService gameParticipantService;
    private final GameRepository gameRepository;
    private final OccurrenceRsvpRepository occurrenceRsvpRepository;
    private final Clock clock;

    @Autowired
    GameFromSeriesServiceImpl(
            SeriesAccess seriesAccess,
            GroupRepository groupRepository,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameWriteGate gameWriteGate,
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            OccurrenceRsvpRepository occurrenceRsvpRepository) {
        this(
                seriesAccess,
                groupRepository,
                occurrenceCalculator,
                gameService,
                gameWriteGate,
                gameParticipantService,
                gameRepository,
                occurrenceRsvpRepository,
                Clock.systemUTC());
    }

    GameFromSeriesServiceImpl(
            SeriesAccess seriesAccess,
            GroupRepository groupRepository,
            SeriesOccurrenceCalculator occurrenceCalculator,
            GameService gameService,
            GameWriteGate gameWriteGate,
            GameParticipantService gameParticipantService,
            GameRepository gameRepository,
            OccurrenceRsvpRepository occurrenceRsvpRepository,
            Clock clock) {
        this.seriesAccess = seriesAccess;
        this.groupRepository = groupRepository;
        this.occurrenceCalculator = occurrenceCalculator;
        this.gameService = gameService;
        this.gameWriteGate = gameWriteGate;
        this.gameParticipantService = gameParticipantService;
        this.gameRepository = gameRepository;
        this.occurrenceRsvpRepository = occurrenceRsvpRepository;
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
        Group group = groupRepository
                .findById(series.getGroupId())
                .orElseThrow(() -> new GroupNotFoundException(series.getGroupId()));
        requireMaterializable(series, group, occurrenceDate);

        Optional<Game> existing = gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, occurrenceDate);
        if (existing.isPresent()) {
            return new MaterializationResult(existing.get(), false);
        }

        Game game = gameService.createGame(toCreateGameRequest(series, group, occurrenceDate), principal);
        occurrenceRsvpRepository.deleteAnswersOfDepartedMembers(seriesId, occurrenceDate, group.getId());
        if (series.getGameDefaults().getParticipationType() == ParticipationType.INDIVIDUAL) {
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
        if (series.isSkipped(occurrenceDate)) {
            throw new OccurrenceSkippedException(series.getId(), occurrenceDate);
        }
        if (!occurrenceCalculator.isOccurrence(series, occurrenceDate)) {
            throw new InvalidOccurrenceDateException(series.getId(), occurrenceDate);
        }
    }

    private CreateGameRequest toCreateGameRequest(GameSeries series, Group group, LocalDate occurrenceDate) {
        CreateGameRequest request = new CreateGameRequest();
        request.setLocalStart(occurrenceCalculator.localStart(series, occurrenceDate));
        request.setTimeZone(group.getTimezone());
        request.setDuration(Duration.ofMinutes(series.getDurationMinutes()));
        request.setVisibility(GameVisibility.PRIVATE);
        request.setGroupId(group.getId());
        request.setSourceSeriesId(series.getId());
        request.setSourceOccurrenceDate(occurrenceDate);
        request.setMetadata(series.getGameDefaults());
        return request;
    }

    private void promoteYesRsvps(Long seriesId, LocalDate occurrenceDate, Game game, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate.lockForWrite(game.getId()).orElseThrow();
        for (OccurrenceRsvp rsvp :
                occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                        seriesId, occurrenceDate, RsvpStatus.YES)) {
            gameParticipantService.createIndividualParticipant(locked, rsvp.getUserId(), principal);
            // Keeps the managed row consistent with markResolvedToGame's bulk update below.
            rsvp.setResolvedToGameId(game.getId());
            if (rsvp.getGuestName() != null) {
                rsvp.setPromotedGuestParticipantId(gameParticipantService
                        .createGuestParticipant(
                                locked, rsvp.getGuestName(), rsvp.getUserId(), GuestSource.RSVP, principal)
                        .getId());
            }
        }
    }
}
