package com.wilton.playground.common.security;

import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class PlaygroundUserJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final PlaygroundUserService playgroundUserService;

    public static final String ROLE_PREFIX = "ROLE-";
    public static final String USER_AUTHORITY = "USER";

    @Autowired
    public PlaygroundUserJwtAuthenticationConverter(PlaygroundUserService playgroundUserService) {
        this.playgroundUserService = playgroundUserService;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt source) {
        String subject = source.getSubject();

        PlaygroundUser playgroundUser = playgroundUserService
                .getUser(subject)
                .orElseGet(() ->
                        // Not found → First login → Provision user
                        playgroundUserService.createUser(source));

        Set<GrantedAuthority> authorities = SecurityUtil.getPrincipalRoles(source).stream()
                .map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role.toUpperCase()))
                .collect(Collectors.toSet());

        authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + USER_AUTHORITY));

        playgroundUser.setAuthorities(authorities);

        // Create Authentication with the User as the principal
        return new JwtAuthenticationToken(source, authorities, playgroundUser.getId()) {
            @Override
            public Object getPrincipal() {
                return playgroundUser;
            }
        };
    }
}
