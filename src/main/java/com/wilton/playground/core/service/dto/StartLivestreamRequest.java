package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.MediaSource;

public record StartLivestreamRequest(
        Long gameId, MediaSource source, String title, String description, String url, String embedUrl) {}
