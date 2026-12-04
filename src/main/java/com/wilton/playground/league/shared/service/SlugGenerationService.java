package com.wilton.playground.league.shared.service;

import com.wilton.playground.league.shared.domain.OwnerType;

public interface SlugGenerationService {

    String generateSlug(String requestedName, OwnerType ownerType, SlugAvailabilityChecker checker);

    @FunctionalInterface
    interface SlugAvailabilityChecker {
        boolean isAvailable(String candidateSlug);
    }
}
