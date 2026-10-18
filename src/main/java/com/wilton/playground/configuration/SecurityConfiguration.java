package com.wilton.playground.configuration;

import com.wilton.playground.configuration.api.exception.PlaygroundDelegatingHandlerExceptionResolver;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.CorsFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfiguration {
    private final CorsFilter corsFilter;
    private final PlaygroundDelegatingHandlerExceptionResolver playgroundDelegatingHandlerExceptionResolver;
    private final PlaygroundPrincipalJwtAuthenticationConverter playgroundPrincipalJwtAuthenticationConverter;

    @Autowired
    public SecurityConfiguration(
            CorsFilter corsFilter,
            PlaygroundDelegatingHandlerExceptionResolver playgroundDelegatingHandlerExceptionResolver,
            PlaygroundPrincipalJwtAuthenticationConverter playgroundPrincipalJwtAuthenticationConverter) {
        this.corsFilter = corsFilter;
        this.playgroundDelegatingHandlerExceptionResolver = playgroundDelegatingHandlerExceptionResolver;
        this.playgroundPrincipalJwtAuthenticationConverter = playgroundPrincipalJwtAuthenticationConverter;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) {
        http.csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(corsFilter, CsrfFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(
                                jwt -> jwt.jwtAuthenticationConverter(playgroundPrincipalJwtAuthenticationConverter))
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**")
                        .permitAll()
                        .requestMatchers("/i18n/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/favicon.ico")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/graphql") // WebSocket handshake
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/graphql")
                        .permitAll()
                        .requestMatchers("/graphiql")
                        .permitAll()
                        // actuator
                        .requestMatchers(HttpMethod.GET, "/actuator/**")
                        .permitAll()
                        // Calendar feeds: clients send no JWT; the ?token= query param is the credential.
                        // All methods, since some calendar clients probe with HEAD.
                        .requestMatchers("/ical/**")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver));
        return http.build();
    }
}
