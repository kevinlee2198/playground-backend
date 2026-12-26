package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStatsChangedEventGraphQLDto;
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
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.reactivestreams.Subscription;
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
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

@RestController
class GameSubscriptionController {
    // A cancelled boundedElastic task is interrupted, and on a virtual thread that closes the database connection it
    // reads from. An executor's task runs to its end.
    private static final Scheduler UNINTERRUPTED = Schedulers.fromExecutor(Thread::startVirtualThread);

    private final GameEventPublisher gameEventPublisher;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameSubscriptionController(
            GameEventPublisher gameEventPublisher,
            GameService gameService,
            GameParticipantService gameParticipantService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());
        gameService
                .getGame(gameId, principal)
                .orElseThrow(() -> new AccessDeniedException("Game not found or not accessible"));
        return startedEventThen(gameId, gameEventPublisher.subscribe(gameId))
                .concatMap(
                        event -> Mono.fromCallable(() -> forSubscriber(event)).subscribeOn(UNINTERRUPTED), 0);
    }

    private GameSubscriptionEventGraphQLDto forSubscriber(GameSubscriptionEvent event) {
        if (event instanceof GameStatsChangedEvent changed) {
            return new GameStatsChangedEventGraphQLDto(
                    changed.gameId(),
                    changed.occurredAt(),
                    changed.category(),
                    changed.rows().get());
        }
        return conversionService.convert(event, GameSubscriptionEventGraphQLDto.class);
    }

    private static Flux<GameSubscriptionEvent> startedEventThen(Long gameId, Flux<GameSubscriptionEvent> events) {
        return Flux.create(subscriber -> {
            OnDemandEventRelay relay = new OnDemandEventRelay(subscriber);
            subscriber.onDispose(relay);
            events.subscribe(relay);
            subscriber.next(new GameSubscriptionStartedEvent(gameId, Instant.now()));
            subscriber.onRequest(relay::request);
        });
    }

    private static class OnDemandEventRelay extends BaseSubscriber<GameSubscriptionEvent> {
        private final FluxSink<GameSubscriptionEvent> subscriber;

        private OnDemandEventRelay(FluxSink<GameSubscriptionEvent> subscriber) {
            this.subscriber = subscriber;
        }

        @Override
        protected void hookOnSubscribe(Subscription subscription) {}

        @Override
        protected void hookOnNext(GameSubscriptionEvent event) {
            subscriber.next(event);
        }

        @Override
        protected void hookOnComplete() {
            subscriber.complete();
        }

        @Override
        protected void hookOnError(Throwable error) {
            subscriber.error(error);
        }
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

    @SchemaMapping(typeName = "GameParticipantAddedEvent", field = "participant")
    public Object participantAddedParticipant(
            GameParticipantAddedEventGraphQLDto event, @ContextValue PlaygroundPrincipal principal) {
        SportType sportType = getSportType(event.gameId(), principal);
        if (event.participationType() == ParticipationType.TEAM) {
            TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(event.participantId(), principal);
            TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
            dto.setSportType(sportType);
            return dto;
        } else {
            IndividualParticipant participant =
                    gameParticipantService.getIndividualParticipantStrict(event.participantId(), principal);
            IndividualParticipantGraphQLDto dto =
                    conversionService.convert(participant, IndividualParticipantGraphQLDto.class);
            dto.setSportType(sportType);
            return dto;
        }
    }

    @SchemaMapping(typeName = "TeamRosterUpdatedEvent", field = "teamInstance")
    public TeamInstanceGraphQLDto teamInstance(
            TeamRosterUpdatedEventGraphQLDto event, @ContextValue PlaygroundPrincipal principal) {
        TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(event.teamInstanceId(), principal);
        TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
        dto.setSportType(getSportType(event.gameId(), principal));
        return dto;
    }

    private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
        return gameService.getGame(gameId, principal).map(Game::getSportType).orElse(null);
    }
}
