package com.wilton.playground.user;

import java.util.Set;
import org.springframework.security.core.GrantedAuthority;

public record PlaygroundPrincipal(
        String id, // sub of the JWT token
        String email,
        String firstName,
        String lastName,
        String displayName,
        Set<GrantedAuthority> authorities) {}
