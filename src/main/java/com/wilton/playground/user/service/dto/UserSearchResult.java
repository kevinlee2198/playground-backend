package com.wilton.playground.user.service.dto;

public record UserSearchResult(
        Long id,
        String username,
        String firstName,
        String lastName,
        String displayName,
        Double similarityScore,
        Double weightedScore) {}
