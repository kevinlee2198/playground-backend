package com.wilton.playground.common.security;

import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record AuthenticationResult(
        PlaygroundPrincipal principal, @Nullable Instant tokenExpiry) {}
