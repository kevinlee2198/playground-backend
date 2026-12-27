package com.wilton.playground.common.live;

import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/** Events for whoever is connected now, sent by key. Nothing is kept for a key without a subscriber. */
public final class LiveEvents<K, E> {
    private static final Logger log = LoggerFactory.getLogger(LiveEvents.class);
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<K, Set<Sinks.Many<E>>> subscribers = new ConcurrentHashMap<>();

    /**
     * {@code first}, then the key's events from the moment the returned flux is subscribed to: once
     * {@code Flux.subscribe} has returned, no event is missed. Events wait while the subscriber has no demand; one that
     * falls 256 events behind, {@code first} included, gets those and then an overflow error, never a gap, and the
     * key's other subscribers are not held up.
     */
    public Flux<E> subscribe(K key, E first) {
        return Flux.defer(() -> {
            Sinks.Many<E> subscriber =
                    Sinks.many().unicast().onBackpressureBuffer(new ArrayBlockingQueue<>(BUFFER_SIZE));
            subscriber.tryEmitNext(first);
            join(key, subscriber);
            return subscriber.asFlux().doFinally(_ -> leave(key, subscriber));
        });
    }

    public void publish(K key, E event) {
        subscribers.getOrDefault(key, Set.of()).forEach(subscriber -> emit(subscriber, event));
    }

    private void emit(Sinks.Many<E> subscriber, E event) {
        synchronized (subscriber) {
            if (subscriber.tryEmitNext(event) == Sinks.EmitResult.FAIL_OVERFLOW) {
                log.warn(
                        "{} did not reach a subscriber that fell {} events behind; its subscription ended",
                        event.getClass().getSimpleName(),
                        BUFFER_SIZE);
                subscriber.tryEmitError(Exceptions.failWithOverflow());
            }
        }
    }

    private void join(K key, Sinks.Many<E> subscriber) {
        subscribers.compute(key, (_, present) -> {
            Set<Sinks.Many<E>> joined = present == null ? ConcurrentHashMap.newKeySet() : present;
            joined.add(subscriber);
            return joined;
        });
    }

    private void leave(K key, Sinks.Many<E> subscriber) {
        subscribers.computeIfPresent(key, (_, present) -> {
            present.remove(subscriber);
            return present.isEmpty() ? null : present;
        });
    }
}
