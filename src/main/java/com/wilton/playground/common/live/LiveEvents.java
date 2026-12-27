package com.wilton.playground.common.live;

import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/** Events for whoever is connected now, sent by key. Nothing is kept for a key without a subscriber. */
public final class LiveEvents<K, E> {
    private static final Logger log = LoggerFactory.getLogger(LiveEvents.class);
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<K, Set<Subscriber<E>>> subscribers = new ConcurrentHashMap<>();

    /**
     * {@code first}, then the key's events from the moment the returned flux is subscribed to: once
     * {@code Flux.subscribe} has returned, no event is missed. Events wait while the subscriber has no demand; one that
     * falls 256 events behind, {@code first} included, gets those and then an overflow error, never a gap, and the
     * key's other subscribers are not held up.
     */
    public Flux<E> subscribe(K key, E first) {
        return subscribe(key, first, _ -> true);
    }

    /** As {@link #subscribe(Object, Object)}, but an event that is not {@code wanted} is left out and never waits. */
    public Flux<E> subscribe(K key, E first, Predicate<E> wanted) {
        return Flux.defer(() -> {
            Subscriber<E> subscriber = new Subscriber<>(
                    Sinks.many().unicast().onBackpressureBuffer(new ArrayBlockingQueue<>(BUFFER_SIZE)), wanted);
            subscriber.sink().tryEmitNext(first);
            join(key, subscriber);
            return subscriber.sink().asFlux().doFinally(_ -> leave(key, subscriber));
        });
    }

    public void publish(K key, E event) {
        subscribers.getOrDefault(key, Set.of()).stream()
                .filter(subscriber -> subscriber.wanted().test(event))
                .forEach(subscriber -> emit(subscriber.sink(), event));
    }

    /** Publishes to every key that has a subscriber the event made for that key. */
    public void publishToEveryKey(Function<K, E> eventOf) {
        subscribers.keySet().forEach(key -> publish(key, eventOf.apply(key)));
    }

    private void emit(Sinks.Many<E> sink, E event) {
        synchronized (sink) {
            if (sink.tryEmitNext(event) == Sinks.EmitResult.FAIL_OVERFLOW) {
                log.warn(
                        "{} did not reach a subscriber that fell {} events behind; its subscription ended",
                        event.getClass().getSimpleName(),
                        BUFFER_SIZE);
                sink.tryEmitError(Exceptions.failWithOverflow());
            }
        }
    }

    private void join(K key, Subscriber<E> subscriber) {
        subscribers.compute(key, (_, present) -> {
            Set<Subscriber<E>> joined = present == null ? ConcurrentHashMap.newKeySet() : present;
            joined.add(subscriber);
            return joined;
        });
    }

    private void leave(K key, Subscriber<E> subscriber) {
        subscribers.computeIfPresent(key, (_, present) -> {
            present.remove(subscriber);
            return present.isEmpty() ? null : present;
        });
    }

    private record Subscriber<E>(Sinks.Many<E> sink, Predicate<E> wanted) {}
}
