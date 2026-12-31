package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.client.SubscriptionErrorException;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;
import reactor.core.publisher.Signal;

final class GameEventFeed implements AutoCloseable {

    static final String STARTED = "GameSubscriptionStartedEvent";
    static final String GAME_CHANGED = "GameChangedEvent";
    static final String STATS_CHANGED = "GameStatsChangedEvent";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final BlockingQueue<Signal<GraphQlTester.Response>> signals = new LinkedBlockingQueue<>();
    private final Disposable subscription;

    GameEventFeed(WebSocketGraphQlTester subscriber, String gameId, String selection) {
        subscription = subscriber
                .document("subscription { gameEvents(gameId: %s) { __typename %s } }".formatted(gameId, selection))
                .executeSubscription()
                .toFlux()
                .materialize()
                .subscribe(signals::add);
    }

    GameEventFeed(WebSocketGraphQlTester subscriber, String gameId, String shareToken, String selection) {
        subscription = subscriber
                .document("subscription($token: String) { gameEvents(gameId: %s, token: $token) { __typename %s } }"
                        .formatted(gameId, selection))
                .variable("token", shareToken)
                .executeSubscription()
                .toFlux()
                .materialize()
                .subscribe(signals::add);
    }

    static GameEventFeed listening(WebSocketGraphQlTester subscriber, String gameId, String selection) {
        GameEventFeed feed = new GameEventFeed(subscriber, gameId, selection);
        assertThat(feed.next()).containsEntry("__typename", STARTED);
        return feed;
    }

    Map<String, Object> next() {
        Signal<GraphQlTester.Response> signal = nextSignal();
        assertThat(signal.isOnNext()).as("an event, not the end").isTrue();
        return signal.get()
                .path("gameEvents")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    Throwable failure() {
        return failureIn(nextSignal());
    }

    Throwable failureAfterEvents() {
        Signal<GraphQlTester.Response> signal = nextSignal();
        while (signal.isOnNext()) {
            signal = nextSignal();
        }
        return failureIn(signal);
    }

    static String classificationOf(Throwable failure) {
        return (String) errorIn(failure).getExtensions().get("classification");
    }

    static Map<String, Object> errorWithoutReference(Throwable failure) {
        ResponseError error = errorIn(failure);
        Map<String, Object> extensions = new HashMap<>(error.getExtensions());
        assertThat(extensions.remove("reference")).isNotNull();
        return Map.of(
                "message", String.valueOf(error.getMessage()),
                "path", error.getPath(),
                "locations", error.getLocations().toString(),
                "extensions", extensions);
    }

    private static ResponseError errorIn(Throwable failure) {
        assertThat(failure).isInstanceOf(SubscriptionErrorException.class);
        List<ResponseError> errors = ((SubscriptionErrorException) failure).getErrors();
        assertThat(errors).hasSize(1);
        return errors.getFirst();
    }

    private static Throwable failureIn(Signal<GraphQlTester.Response> signal) {
        assertThat(signal.isOnError()).as("the end with an error").isTrue();
        return signal.getThrowable();
    }

    private Signal<GraphQlTester.Response> nextSignal() {
        try {
            Signal<GraphQlTester.Response> signal = signals.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(signal != null).as("something arrives").isTrue();
            return signal;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        subscription.dispose();
    }
}
