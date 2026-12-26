package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStatsChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.util.Objects;
import java.util.Set;
import org.reactivestreams.Subscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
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
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final BlockedUserContext.Factory blockedUserContextFactory;

    @Autowired
    GameSubscriptionController(
            GameEventPublisher gameEventPublisher,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            BlockedUserContext.Factory blockedUserContextFactory) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.blockedUserContextFactory = blockedUserContextFactory;
    }

    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        PlaygroundPrincipal subscriber = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());
        gameService.getGame(gameId, subscriber).orElseThrow(GameSubscriptionController::notAccessible);
        return startedEventThen(gameId, gameEventPublisher.subscribe(gameId))
                .concatMap(
                        event -> Mono.fromCallable(() -> forSubscriber(subscriber, event))
                                .subscribeOn(UNINTERRUPTED),
                        0);
    }

    private GameSubscriptionEventGraphQLDto forSubscriber(PlaygroundPrincipal subscriber, GameSubscriptionEvent event) {
        return switch (event) {
            case GameSubscriptionStartedEvent started ->
                new GameSubscriptionStartedEventGraphQLDto(gameFor(subscriber, started.gameId()));
            case GameChangedEvent changed -> new GameChangedEventGraphQLDto(gameFor(subscriber, changed.gameId()));
            case GameStatsChangedEvent changed ->
                new GameStatsChangedEventGraphQLDto(
                        changed.category(), changed.rows().get());
        };
    }

    private GameGraphQLDto gameFor(PlaygroundPrincipal subscriber, Long gameId) {
        BlockedUserContext blockedUserContext = SecurityConstants.ANONYMOUS_USER_ID.equals(subscriber.id())
                ? BlockedUserContext.empty()
                : blockedUserContextFactory.create(subscriber.id());
        return gameService
                .getGames(Set.of(gameId), Scrollable.ofSize(1), subscriber.withEmptyAttributes(), blockedUserContext)
                .stream()
                .findFirst()
                .map(gameGraphQLDtoFactory::create)
                .orElseThrow(GameSubscriptionController::notAccessible);
    }

    private static AccessDeniedException notAccessible() {
        return new AccessDeniedException("Game not found or not accessible");
    }

    private static Flux<GameSubscriptionEvent> startedEventThen(Long gameId, Flux<GameSubscriptionEvent> events) {
        return Flux.create(subscriber -> {
            OnDemandEventRelay relay = new OnDemandEventRelay(subscriber);
            subscriber.onDispose(relay);
            events.subscribe(relay);
            subscriber.next(new GameSubscriptionStartedEvent(gameId));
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
}
