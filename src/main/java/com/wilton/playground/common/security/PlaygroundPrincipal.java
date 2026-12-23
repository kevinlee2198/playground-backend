package com.wilton.playground.common.security;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The authenticated principal for a single request.
 *
 * <p>The {@code attributes} map is a per-request scratch-pad used to memoise derived data that
 * authorization layers (e.g. Cerbos) need on the principal — module-specific role memberships,
 * admin sets, etc. The map is initialised fresh when the principal is minted by
 * {@code PlaygroundPrincipalJwtAuthenticationConverter} and is discarded with the principal at
 * the end of the request. A WebSocket session keeps one principal from {@code connection_init}
 * onwards, so each operation on it runs on a {@link #withEmptyAttributes()} copy, and each
 * subscription event clears that copy's map — memoised roles never outlive one result.
 *
 * <p>Keys are free-form strings owned by the module that loads the attribute. Values are opaque
 * to this type; callers cast to the expected type. {@link #getAttribute(String, Supplier)}
 * lazily computes values so that endpoints which do not require a given attribute never pay its
 * load cost, and caches them everywhere but in a transaction that can write.
 *
 * <p>The map MUST be a {@link ConcurrentMap} (typically {@code ConcurrentHashMap}) because
 * Spring GraphQL data fetchers run on virtual threads and may access the principal concurrently.
 */
public record PlaygroundPrincipal(
        Long id,
        String username,
        String email,
        String firstName,
        String lastName,
        String displayName,
        Set<GrantedAuthority> authorities,
        Locale locale,
        ConcurrentMap<String, Object> attributes) {

    /**
     * Returns the value stored under {@code key}, computing it via {@code loader} and caching the
     * result on first access. Thread-safe for concurrent data-fetcher access.
     *
     * <p>In a transaction that can write, every call runs {@code loader}, and the cache is neither read nor filled. Such
     * a transaction may check rights, wait for a lock and check again, and the second check must see a role that was
     * taken away during the wait. A loader must therefore read plain values: an entity that the transaction loaded
     * before keeps its old state.
     *
     * @param key    attribute key (namespaced per module)
     * @param loader supplier invoked on a cache miss, and on every call in a transaction that can write
     * @param <T>    expected value type; callers are responsible for matching loader return type
     * @return the cached (or freshly loaded) value
     */
    @SuppressWarnings("unchecked")
    public <T> T getAttribute(String key, Supplier<T> loader) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return loader.get();
        }
        return (T) attributes.computeIfAbsent(key, k -> loader.get());
    }

    /** The same identity with an empty {@link #attributes} map, for a principal that outlives one request. */
    public PlaygroundPrincipal withEmptyAttributes() {
        return new PlaygroundPrincipal(
                id, username, email, firstName, lastName, displayName, authorities, locale, new ConcurrentHashMap<>());
    }

    /**
     * Principal identity is defined by {@link #id} alone. The auto-generated record {@code equals}
     * would treat two principals with different loaded {@link #attributes} maps as unequal, which
     * breaks naive usage of this record in a {@code Set} or as a {@code Map} key.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof PlaygroundPrincipal p && Objects.equals(id, p.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
