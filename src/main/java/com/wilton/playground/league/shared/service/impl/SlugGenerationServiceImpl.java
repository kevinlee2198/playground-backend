package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Default {@link SlugGenerationService} implementation. See design §14.4. */
@Service
public class SlugGenerationServiceImpl implements SlugGenerationService {

    private static final Logger log = LoggerFactory.getLogger(SlugGenerationServiceImpl.class);

    /** Maximum length of a generated slug base before the suffix is appended. */
    private static final int MAX_SLUG_LENGTH = 60;

    /** First collision suffix (also the suffix used when the base hits a reserved word). */
    private static final int FIRST_SUFFIX = 2;

    /** Last collision suffix attempted before giving up. */
    private static final int LAST_SUFFIX = 99;

    /** Reserved words per requirements §10 — never allowed as a bare slug. */
    private static final Set<String> RESERVED_SLUGS = Set.of(
            "admin", "api", "new", "org", "league", "group", "settings", "health", "graphql", ".well-known", "ical");

    @Autowired
    public SlugGenerationServiceImpl() {}

    @Override
    public String generateSlug(String requestedName, OwnerType ownerType, SlugAvailabilityChecker checker) {
        String base = slugify(requestedName);
        if (base.isEmpty()) {
            throw new SlugUnavailableException(requestedName == null ? "" : requestedName, ownerType.name());
        }

        // Reserved word → skip the bare form and begin with the `-2` suffix.
        if (RESERVED_SLUGS.contains(base)) {
            log.debug("Slug base '{}' is reserved; starting suffix loop for ownerType={}", base, ownerType);
            return findAvailableWithSuffix(base, ownerType, checker);
        }

        if (checker.isAvailable(base)) {
            return base;
        }

        return findAvailableWithSuffix(base, ownerType, checker);
    }

    private String findAvailableWithSuffix(String base, OwnerType ownerType, SlugAvailabilityChecker checker) {
        for (int i = FIRST_SUFFIX; i <= LAST_SUFFIX; i++) {
            String candidate = base + "-" + i;
            if (checker.isAvailable(candidate)) {
                return candidate;
            }
        }
        log.warn("Exhausted slug suffix range for base='{}' ownerType={}", base, ownerType);
        throw new SlugUnavailableException(base, ownerType.name());
    }

    /**
     * Normalize + slugify: NFKD normalize (strips combining marks such as accents), remove
     * non-alphanumeric/whitespace/hyphen characters, lowercase, collapse whitespace/hyphen runs to
     * a single {@code -}, trim leading/trailing hyphens, truncate to {@link #MAX_SLUG_LENGTH}.
     */
    private static String slugify(String input) {
        if (input == null) {
            return "";
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFKD)
                // Strip unicode combining marks (accents/diacritics).
                .replaceAll("\\p{M}+", "")
                // Replace any non-alphanumeric/non-space/non-hyphen character with a space so it
                // acts as a separator (not silently concatenated).
                .replaceAll("[^a-zA-Z0-9\\s-]", " ")
                .toLowerCase(Locale.ROOT)
                .trim()
                // Collapse any run of whitespace and/or hyphens into a single hyphen.
                .replaceAll("[\\s-]+", "-");

        // Trim leading/trailing hyphens that might remain after normalization.
        int start = 0;
        int end = normalized.length();
        while (start < end && normalized.charAt(start) == '-') {
            start++;
        }
        while (end > start && normalized.charAt(end - 1) == '-') {
            end--;
        }
        String trimmed = normalized.substring(start, end);

        if (trimmed.length() > MAX_SLUG_LENGTH) {
            trimmed = trimmed.substring(0, MAX_SLUG_LENGTH);
            // Truncation may leave a trailing hyphen — strip it.
            while (!trimmed.isEmpty() && trimmed.charAt(trimmed.length() - 1) == '-') {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
        }
        return trimmed;
    }
}
