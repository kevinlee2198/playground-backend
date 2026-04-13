package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.event.GameStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.statistic.service.BasketballStatsService;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(GameSubscriptionController.class)
class GameSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameEventPublisher gameEventPublisher;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private BasketballStatsService basketballStatsService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Test
    void gameEvents_streamsEvents() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.of(new Game(1L)));

        var serviceEvent = new GameStartedEvent(1L, Instant.now());
        var dto = new GameStartedEventGraphQLDto(1L, Instant.now());

        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.just(serviceEvent));
        when(conversionService.convert(any(GameSubscriptionEvent.class), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto);

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                            ... on GameStartedEvent {
                              occurredAt
                            }
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(1).verifyComplete();
    }

    @Test
    void gameEvents_streamsEmptyFlux_whenNoEvents() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.of(new Game(1L)));
        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.empty());

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).verifyComplete();
    }

    @Test
    void gameEvents_streamsMultipleEvents() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.of(new Game(1L)));

        var event1 = new GameStartedEvent(1L, Instant.now());
        var event2 = new GameStartedEvent(1L, Instant.now());

        var dto1 = new GameStartedEventGraphQLDto(1L, Instant.now());
        var dto2 = new GameStartedEventGraphQLDto(1L, Instant.now());

        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.just(event1, event2));
        when(conversionService.convert(eq(event1), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(event2), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto2);

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(2).verifyComplete();
    }
}
