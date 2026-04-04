package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.event.BoxScoreSavedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameScoreUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class GameSubscriptionController {
    private final GameEventPublisher gameEventPublisher;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    public GameSubscriptionController(
            GameEventPublisher gameEventPublisher,
            GameService gameService,
            GameParticipantService gameParticipantService,
            BasketballBoxScoreService basketballBoxScoreService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());
        // getGame() performs the full Cerbos READ check including visibility-based
        // conditions. For PRIVATE games, this rejects subscriptions from users who
        // are not a manager, participant, or invitee. Anonymous users can only
        // subscribe to PUBLIC and PROTECTED games.
        gameService
                .getGame(gameId, principal)
                .orElseThrow(() -> new AccessDeniedException("Game not found or not accessible"));
        return gameEventPublisher
                .subscribe(gameId)
                .map(event -> conversionService.convert(event, GameSubscriptionEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "GameEvent", field = "game")
    public Map<GameSubscriptionEventGraphQLDto, GameGraphQLDto> game(
            List<GameSubscriptionEventGraphQLDto> events,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = events.stream()
                .map(GameSubscriptionEventGraphQLDto::gameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameCache = gameGraphQLDtoFactory.createMap(gameService
                .getGames(gameIds, Scrollable.ofSize(gameIds.size()), principal, blockedUserContext)
                .getContent());

        // Use HashMap — Collectors.toMap throws NPE on null values
        Map<GameSubscriptionEventGraphQLDto, GameGraphQLDto> result = new HashMap<>();
        for (GameSubscriptionEventGraphQLDto event : events) {
            result.put(event, gameCache.get(event.gameId()));
        }
        return result;
    }

    @SchemaMapping(typeName = "GameScoreUpdatedEvent", field = "participant")
    public Object scoreUpdatedParticipant(
            GameScoreUpdatedEventGraphQLDto event, @ContextValue PlaygroundPrincipal principal) {
        return resolveParticipant(event.participantId(), event.participationType(), event.gameId(), principal);
    }

    @SchemaMapping(typeName = "GameParticipantAddedEvent", field = "participant")
    public Object participantAddedParticipant(
            GameParticipantAddedEventGraphQLDto event, @ContextValue PlaygroundPrincipal principal) {
        return resolveParticipant(event.participantId(), event.participationType(), event.gameId(), principal);
    }

    @SchemaMapping(typeName = "TeamRosterUpdatedEvent", field = "teamInstance")
    public TeamInstanceGraphQLDto teamInstance(
            TeamRosterUpdatedEventGraphQLDto event, @ContextValue PlaygroundPrincipal principal) {
        TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(event.teamInstanceId(), principal);
        TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
        dto.setSportType(getSportType(event.gameId(), principal));
        return dto;
    }

    @SchemaMapping(typeName = "BoxScoreSavedEvent", field = "basketballBoxScores")
    public List<BasketballBoxScoreGraphQLDto> basketballBoxScores(
            BoxScoreSavedEventGraphQLDto event,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        var scrollable = Scrollable.ofSize(event.boxScoreIds().size());
        return basketballBoxScoreService
                .getBoxScores(Set.of(event.gameId()), Set.of(), scrollable, principal, blockedUserContext)
                .getContent()
                .stream()
                .filter(bs -> event.boxScoreIds().contains(bs.getId()))
                .map(bs -> conversionService.convert(bs, BasketballBoxScoreGraphQLDto.class))
                .toList();
    }

    private Object resolveParticipant(
            Long participantId, ParticipationType type, Long gameId, PlaygroundPrincipal principal) {
        SportType sportType = getSportType(gameId, principal);
        if (type == ParticipationType.TEAM) {
            TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(participantId, principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(sportType);
            return dto;
        } else {
            IndividualParticipant participant =
                    gameParticipantService.getIndividualParticipantStrict(participantId, principal);
            IndividualParticipantGraphQLDto dto =
                    conversionService.convert(participant, IndividualParticipantGraphQLDto.class);
            dto.setSportType(sportType);
            return dto;
        }
    }

    private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
        return gameService.getGame(gameId, principal).map(Game::getSportType).orElse(null);
    }
}
