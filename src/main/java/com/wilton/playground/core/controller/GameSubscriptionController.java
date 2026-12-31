package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.event.GameChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStatsChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameAudienceChangedEvent;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriberRoleLostEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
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

    @Autowired
    GameSubscriptionController(
            GameEventPublisher gameEventPublisher,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId, @Argument String token, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameService.getGame(gameId, principal, token).orElseThrow(GameSubscriptionController::notAccessible);
        return gameEventPublisher
                .subscribe(gameId, SecurityUtil.signedInId(principal))
                .concatMap(
                        event -> Mono.fromCallable(() -> forSubscriber(principal, token, event))
                                .subscribeOn(UNINTERRUPTED),
                        0);
    }

    private GameSubscriptionEventGraphQLDto forSubscriber(
            PlaygroundPrincipal subscriber, String token, GameSubscriptionEvent event) {
        return switch (event) {
            case GameSubscriptionStartedEvent started ->
                new GameSubscriptionStartedEventGraphQLDto(
                        gameGraphQLDtoFactory.create(readableGame(subscriber, token, started.gameId())));
            case GameChangedEvent _, GameSubscriberRoleLostEvent _, GameAudienceChangedEvent _ ->
                new GameChangedEventGraphQLDto(
                        gameGraphQLDtoFactory.create(readableGame(subscriber, token, event.gameId())));
            case GameStatsChangedEvent changed -> {
                if (token != null) {
                    readableGame(subscriber, token, changed.gameId());
                }
                yield new GameStatsChangedEventGraphQLDto(
                        changed.category(), changed.rows().get());
            }
        };
    }

    private Game readableGame(PlaygroundPrincipal subscriber, String token, Long gameId) {
        PlaygroundPrincipal viewer = subscriber == null ? null : subscriber.withEmptyAttributes();
        Set<Long> openedByTheLink = token == null ? Set.of() : gameService.findLinkedGameIds(Set.of(token));
        return gameService.getGames(Set.of(gameId), Scrollable.ofSize(1), viewer, openedByTheLink).stream()
                .findFirst()
                .orElseThrow(GameSubscriptionController::notAccessible);
    }

    private static AccessDeniedException notAccessible() {
        return new AccessDeniedException("Game not found or not accessible");
    }
}
