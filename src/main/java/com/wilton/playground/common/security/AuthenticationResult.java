package com.wilton.playground.common.security;

import java.time.Instant;

public record AuthenticationResult(PlaygroundPrincipal principal, Instant tokenExpiry) {}
