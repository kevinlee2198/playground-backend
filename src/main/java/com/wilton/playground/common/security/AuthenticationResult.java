package com.wilton.playground.common.security;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record AuthenticationResult(
        PlaygroundPrincipal principal, @Nullable Instant tokenExpiry) {}
