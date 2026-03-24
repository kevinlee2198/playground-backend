package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.core.UrlResolutionErrorCode;

public record UrlResolutionError(String message, UrlResolutionErrorCode errorCode) {}
