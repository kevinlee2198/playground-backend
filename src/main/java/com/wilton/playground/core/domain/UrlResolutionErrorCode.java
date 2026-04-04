package com.wilton.playground.core.domain;

public enum UrlResolutionErrorCode {
    INVALID_SCHEME,
    SSRF_BLOCKED,
    TIMEOUT,
    UNREACHABLE,
    UNSUPPORTED_FORMAT
}
