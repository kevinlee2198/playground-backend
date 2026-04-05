package com.wilton.playground.common.security;

import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.GrantedAuthority;

public record PlaygroundPrincipal(
        String id, // sub of the JWT token
        String username,
        String email,
        String firstName,
        String lastName,
        String displayName,
        Set<GrantedAuthority> authorities,
        Locale locale) {}
