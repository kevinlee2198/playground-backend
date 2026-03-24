package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.MediaSource;

public record StartLivestreamRequest(
        Long gameId, MediaSource source, String title, String description, String url, String embedUrl) {}
