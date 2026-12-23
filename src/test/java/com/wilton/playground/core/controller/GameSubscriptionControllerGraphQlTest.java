package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.converter.GameSubscriptionEventToGameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.statistic.service.BasketballStatsService;
import graphql.GraphQLError;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.execution.SubscriptionPublisherException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import reactor.test.publisher.TestPublisher;

@GraphQlTest(GameSubscriptionController.class)
class GameSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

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

    @BeforeEach
    void setUp() {
        setAuthentication(TestConstants.principal(1L));
        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.of(new Game(1L)));
        var converter = new GameSubscriptionEventToGameSubscriptionEventGraphQLDto();
        when(conversionService.convert(any(GameSubscriptionEvent.class), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenAnswer(invocation -> converter.convert(invocation.getArgument(0)));
    }

    @Test
    void gameEvents_startedEventFirst_evenWhenEventsAreAlreadyWaiting() {
        when(gameEventPublisher.subscribe(1L))
                .thenReturn(Flux.just(new GameStartedEvent(1L, Instant.now()), new GameEndedEvent(1L, Instant.now())));

        StepVerifier.create(gameEventTypes())
                .expectNext("GameSubscriptionStartedEvent", "GameStartedEvent", "GameEndedEvent")
                .expectComplete()
                .verify(TIMEOUT);
    }

    @Test
    void gameEvents_isListeningBeforeTheStartedEvent_andStopsWhenTheSubscriberLeaves() {
        TestPublisher<GameSubscriptionEvent> events = TestPublisher.create();
        when(gameEventPublisher.subscribe(1L)).thenReturn(events.flux());

        StepVerifier.create(gameEventTypes().doOnNext(_ -> events.assertSubscribers(1)))
                .expectNext("GameSubscriptionStartedEvent")
                .then(() -> events.next(new GameStartedEvent(1L, Instant.now())))
                .expectNext("GameStartedEvent")
                .thenCancel()
                .verify(TIMEOUT);

        events.assertCancelled();
    }

    @Test
    void gameEvents_failingEvents_endTheSubscriptionWithAnError() {
        TestPublisher<GameSubscriptionEvent> events = TestPublisher.create();
        when(gameEventPublisher.subscribe(1L)).thenReturn(events.flux());

        StepVerifier.create(gameEventTypes())
                .expectNext("GameSubscriptionStartedEvent")
                .then(() -> events.error(new IllegalStateException("overrun")))
                .expectError()
                .verify(TIMEOUT);
    }

    @Test
    void gameEvents_unreadableGame_isRefusedWithoutAnyEvent() {
        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.empty());

        StepVerifier.create(gameEventTypes())
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(
                                SubscriptionPublisherException.class,
                                refusal -> assertThat(refusal.getErrors())
                                        .extracting(GraphQLError::getErrorType)
                                        .containsExactly(ErrorType.FORBIDDEN)))
                .verify(TIMEOUT);

        verifyNoInteractions(gameEventPublisher);
    }

    private Flux<String> gameEventTypes() {
        return graphQlTester
                .document("subscription { gameEvents(gameId: \"1\") { __typename occurredAt } }")
                .executeSubscription()
                .toFlux("gameEvents.__typename", String.class);
    }
}
