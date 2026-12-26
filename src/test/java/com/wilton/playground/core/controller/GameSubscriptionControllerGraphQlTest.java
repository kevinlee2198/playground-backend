package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import graphql.GraphQLError;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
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
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @BeforeEach
    void setUp() {
        setAuthentication(TestConstants.principal(1L));
        Game game = new Game(1L);
        when(gameService.getGame(eq(1L), any(PlaygroundPrincipal.class))).thenReturn(Optional.of(game));
        when(gameService.getGames(
                        eq(Set.of(1L)),
                        any(Scrollable.class),
                        any(PlaygroundPrincipal.class),
                        any(BlockedUserContext.class)))
                .thenReturn(windowOf(game));
        when(gameGraphQLDtoFactory.create(game)).thenReturn(new GameGraphQLDto());
    }

    @Test
    void gameEvents_startedEventFirst_evenWhenEventsAreAlreadyWaiting() {
        when(gameEventPublisher.subscribe(1L))
                .thenReturn(Flux.just(new GameChangedEvent(1L), new GameChangedEvent(1L)));

        StepVerifier.create(gameEventTypes())
                .expectNext("GameSubscriptionStartedEvent", "GameChangedEvent", "GameChangedEvent")
                .expectComplete()
                .verify(TIMEOUT);
    }

    @Test
    void gameEvents_isListeningBeforeTheStartedEvent_andStopsWhenTheSubscriberLeaves() {
        TestPublisher<GameSubscriptionEvent> events = TestPublisher.create();
        when(gameEventPublisher.subscribe(1L)).thenReturn(events.flux());

        StepVerifier.create(gameEventTypes().doOnNext(_ -> events.assertSubscribers(1)))
                .expectNext("GameSubscriptionStartedEvent")
                .then(() -> events.next(new GameChangedEvent(1L)))
                .expectNext("GameChangedEvent")
                .thenCancel()
                .verify(TIMEOUT);

        events.assertCancelled();
    }

    @Test
    void gameEvents_eachGameIsReadWithTheRolesAndBlocksOfThatMoment() {
        AtomicReference<String> role = new AtomicReference<>("admin");
        stubNoBlockedUsers(1L);
        List<Object> seen = new CopyOnWriteArrayList<>();
        when(gameService.getGames(
                        eq(Set.of(1L)),
                        any(Scrollable.class),
                        any(PlaygroundPrincipal.class),
                        any(BlockedUserContext.class)))
                .thenAnswer(invocation -> {
                    PlaygroundPrincipal viewer = invocation.getArgument(2);
                    BlockedUserContext blocked = invocation.getArgument(3);
                    seen.add(viewer.<String>getAttribute("role", role::get));
                    seen.add(blocked.getBlockedUserIds());
                    return windowOf(new Game(1L));
                });
        when(gameGraphQLDtoFactory.create(any(Game.class))).thenReturn(new GameGraphQLDto());
        TestPublisher<GameSubscriptionEvent> events = TestPublisher.create();
        when(gameEventPublisher.subscribe(1L)).thenReturn(events.flux());

        StepVerifier.create(gameEventTypes())
                .expectNext("GameSubscriptionStartedEvent")
                .then(() -> {
                    role.set("none");
                    stubBlockedUser(1L, 2L);
                    events.next(new GameChangedEvent(1L));
                })
                .expectNext("GameChangedEvent")
                .thenCancel()
                .verify(TIMEOUT);

        assertThat(seen).containsExactly("admin", Set.of(), "none", Set.of(2L));
    }

    @Test
    void gameEvents_gameNoLongerReadable_endsForbidden_andReadsNoRowsAfterIt() {
        AtomicBoolean rowsRead = new AtomicBoolean();
        TestPublisher<GameSubscriptionEvent> events = TestPublisher.create();
        when(gameEventPublisher.subscribe(1L)).thenReturn(events.flux().onBackpressureBuffer());

        StepVerifier.create(gameEventTypes())
                .expectNext("GameSubscriptionStartedEvent")
                .then(() -> {
                    when(gameService.getGames(
                                    eq(Set.of(1L)),
                                    any(Scrollable.class),
                                    any(PlaygroundPrincipal.class),
                                    any(BlockedUserContext.class)))
                            .thenReturn(windowOf());
                    events.next(new GameChangedEvent(1L), new GameStatsChangedEvent(1L, StatCategory.BASKETBALL, () -> {
                        rowsRead.set(true);
                        return List.of();
                    }));
                })
                .expectErrorSatisfies(GameSubscriptionControllerGraphQlTest::assertForbidden)
                .verify(TIMEOUT);

        events.assertCancelled();
        assertThat(rowsRead).isFalse();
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
                .expectErrorSatisfies(GameSubscriptionControllerGraphQlTest::assertForbidden)
                .verify(TIMEOUT);

        verifyNoInteractions(gameEventPublisher);
    }

    private static void assertForbidden(Throwable error) {
        assertThat(error)
                .isInstanceOfSatisfying(
                        SubscriptionPublisherException.class,
                        refusal -> assertThat(refusal.getErrors())
                                .extracting(GraphQLError::getErrorType)
                                .containsExactly(ErrorType.FORBIDDEN));
    }

    private static Window<Game> windowOf(Game... games) {
        return Window.from(List.of(games), ScrollPosition::offset, false);
    }

    private Flux<String> gameEventTypes() {
        return graphQlTester
                .document("subscription { gameEvents(gameId: \"1\") { __typename } }")
                .executeSubscription()
                .toFlux("gameEvents.__typename", String.class);
    }
}
