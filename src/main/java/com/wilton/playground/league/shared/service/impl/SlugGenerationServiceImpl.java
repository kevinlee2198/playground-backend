package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class SlugGenerationServiceImpl implements SlugGenerationService {

    private static final Logger log = LoggerFactory.getLogger(SlugGenerationServiceImpl.class);

    private static final int MAX_SLUG_LENGTH = 60;

    private static final int FIRST_SUFFIX = 2;

    private static final int LAST_SUFFIX = 99;

    private static final Set<String> RESERVED_SLUGS = Set.of(
            "admin", "api", "new", "org", "league", "group", "settings", "health", "graphql", ".well-known", "ical");

    @Autowired
    SlugGenerationServiceImpl() {}

    @Override
    public String generateSlug(String requestedName, OwnerType ownerType, SlugAvailabilityChecker checker) {
        String base = slugify(requestedName);
        if (base.isEmpty()) {
            throw new SlugUnavailableException(Objects.requireNonNullElse(requestedName, ""), ownerType.name());
        }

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

    private static String slugify(String input) {
        if (input == null) {
            return "";
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^a-zA-Z0-9\\s-]", " ")
                .toLowerCase(Locale.ROOT)
                .trim()
                .replaceAll("[\\s-]+", "-");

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
            while (!trimmed.isEmpty() && trimmed.charAt(trimmed.length() - 1) == '-') {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
        }
        return trimmed;
    }
}
