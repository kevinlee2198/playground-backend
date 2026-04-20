package com.wilton.playground.league.shared.service;

import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Generates URL-safe slugs for owner resources (Organization, League, Group) with collision
 * resolution and reserved-word avoidance.
 *
 * <p>The service is decoupled from any specific repository — callers pass a {@link
 * SlugAvailabilityChecker} that encodes the uniqueness scope for their resource (globally unique
 * for Organization/Group, unique-within-organization for League).
 *
 * <p>See design §14.4 for the authoritative algorithm.
 */
public interface SlugGenerationService {

    /**
     * Generate an available slug derived from {@code requestedName}.
     *
     * <p>Algorithm:
     *
     * <ol>
     *   <li>Normalize and slugify the name (lowercase, ASCII, non-alphanumeric replaced with
     *       {@code -}, hyphens collapsed/trimmed, truncated to 60 chars).
     *   <li>If the slugified base is a reserved word, append {@code -2} and start the collision
     *       loop there.
     *   <li>If the base is available, return it.
     *   <li>Otherwise try {@code base-2}, {@code base-3}, ..., {@code base-99} — first available
     *       wins.
     *   <li>If all 99 suffixes are taken, throw {@link SlugUnavailableException}.
     * </ol>
     *
     * @param requestedName the human-readable name the slug should be derived from
     * @param ownerType the owner kind (used for logging/observability scope only — does not
     *     change the algorithm)
     * @param checker uniqueness predicate — returns {@code true} when the candidate slug is
     *     available within the caller's scope
     * @return an available slug
     * @throws SlugUnavailableException if the name slugifies to an empty string or if all 99
     *     suffixed candidates are taken
     */
    String generateSlug(String requestedName, OwnerType ownerType, SlugAvailabilityChecker checker);

    /** Availability predicate: returns {@code true} when {@code candidateSlug} is free to use. */
    @FunctionalInterface
    interface SlugAvailabilityChecker {
        boolean isAvailable(String candidateSlug);
    }
}
