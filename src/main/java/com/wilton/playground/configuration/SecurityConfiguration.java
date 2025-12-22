package com.wilton.playground.configuration;

import com.wilton.playground.common.security.PlaygroundUserJwtAuthenticationConverter;
import com.wilton.playground.configuration.api.exception.PlaygroundDelegatingHandlerExceptionResolver;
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
    private final PlaygroundUserJwtAuthenticationConverter playgroundUserJwtAuthenticationConverter;

    @Autowired
    public SecurityConfiguration(
            CorsFilter corsFilter,
            PlaygroundDelegatingHandlerExceptionResolver playgroundDelegatingHandlerExceptionResolver,
            PlaygroundUserJwtAuthenticationConverter playgroundUserJwtAuthenticationConverter) {
        this.corsFilter = corsFilter;
        this.playgroundDelegatingHandlerExceptionResolver = playgroundDelegatingHandlerExceptionResolver;
        this.playgroundUserJwtAuthenticationConverter = playgroundUserJwtAuthenticationConverter;
    }

    // https://spring.io/blog/2022/02/21/spring-security-without-the-websecurityconfigureradapter
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(corsFilter, CsrfFilter.class)
                .sessionManagement(
                        sessionManagement -> sessionManagement.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oAuth2ResourceServerConfigurer -> oAuth2ResourceServerConfigurer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(playgroundUserJwtAuthenticationConverter))
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver))
                .authorizeHttpRequests(
                        authorizationManagerRequestMatcherRegistry -> authorizationManagerRequestMatcherRegistry
                                .requestMatchers(HttpMethod.OPTIONS, "/**")
                                .permitAll()
                                .requestMatchers("/i18n/**")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/favicon.ico")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/comment*",
                                        "/api/comment/*",
                                        "/api/company*",
                                        "/api/company/*",
                                        "/api/job-posting/*",
                                        "/api/post*",
                                        "/api/post/*",
                                        "/api/vote*")
                                .permitAll()
                                // actuator
                                .requestMatchers(HttpMethod.GET, "/actuator/**")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .exceptionHandling(httpSecurityExceptionHandlingConfigurer -> httpSecurityExceptionHandlingConfigurer
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver));
        return http.build();
    }
}
