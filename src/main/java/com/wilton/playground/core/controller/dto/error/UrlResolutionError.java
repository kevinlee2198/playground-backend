package com.wilton.playground.core.controller.dto.error;

import com.wilton.playground.core.domain.UrlResolutionErrorCode;

public record UrlResolutionError(String message, UrlResolutionErrorCode errorCode) {}
