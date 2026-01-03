package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.LivestreamProvider;
import jakarta.validation.constraints.NotNull;
import java.net.URI;

public record StartLivestreamInputGraphQLDto(
        @NotNull Long gameId, LivestreamProvider provider, String title, String description, URI streamUrl) {}
