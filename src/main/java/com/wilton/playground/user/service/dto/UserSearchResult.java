package com.wilton.playground.user.service.dto;

public record UserSearchResult(
        String id,
        String email,
        String firstName,
        String lastName,
        String displayName,
        Double similarityScore // Maps to max_similarity column
        ) {}
