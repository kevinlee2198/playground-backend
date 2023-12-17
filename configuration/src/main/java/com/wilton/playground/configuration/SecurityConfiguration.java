package com.wilton.playground.configuration;

import com.wilton.playground.configuration.security.PlaygroundDelegatingHandlerExceptionResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.MvcRequestMatcher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.handler.HandlerMappingIntrospector;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfiguration {
    private final CorsFilter corsFilter;
    private final PlaygroundDelegatingHandlerExceptionResolver playgroundDelegatingHandlerExceptionResolver;

    @Autowired
    public SecurityConfiguration(CorsFilter corsFilter, PlaygroundDelegatingHandlerExceptionResolver playgroundDelegatingHandlerExceptionResolver) {
        this.corsFilter = corsFilter;
        this.playgroundDelegatingHandlerExceptionResolver = playgroundDelegatingHandlerExceptionResolver;
    }

    // https://spring.io/blog/2022/02/21/spring-security-without-the-websecurityconfigureradapter
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, MvcRequestMatcher.Builder mvc) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(corsFilter, CsrfFilter.class)
                .sessionManagement(sessionManagement -> sessionManagement.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oAuth2ResourceServerConfigurer -> oAuth2ResourceServerConfigurer
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver))
                .authorizeHttpRequests(authorizationManagerRequestMatcherRegistry -> authorizationManagerRequestMatcherRegistry
                        .requestMatchers(mvc.pattern(HttpMethod.OPTIONS, "/**")).permitAll()
                        .requestMatchers(mvc.pattern("/i18n/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.GET,"/api/player")).authenticated()
                        .requestMatchers(mvc.pattern(HttpMethod.GET,"/api/player/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/api/team/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/api/game/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/api/statistics/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/api/livestream/**")).permitAll()
                        // search
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/api/search/**")).permitAll()
                        .requestMatchers(mvc.pattern(HttpMethod.POST, "/api/search/**")).permitAll()
                        // actuator
                        .requestMatchers(mvc.pattern(HttpMethod.GET, "/actuator/**")).permitAll()
                        // h2 console for dev db access
                        .requestMatchers(mvc.pattern("/h2-console/**")).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(httpSecurityExceptionHandlingConfigurer -> httpSecurityExceptionHandlingConfigurer
                        .authenticationEntryPoint(playgroundDelegatingHandlerExceptionResolver)
                        .accessDeniedHandler(playgroundDelegatingHandlerExceptionResolver));
        return http.build();
    }

    @Scope("prototype")
    @Bean
    public MvcRequestMatcher.Builder mvc(HandlerMappingIntrospector introspector) {
        return new MvcRequestMatcher.Builder(introspector);
    }

    @Bean
    public WebSecurityCustomizer webSecurityCustomizer(MvcRequestMatcher.Builder mvc) {
        return web -> web
                .ignoring()
                .requestMatchers(mvc.pattern(HttpMethod.OPTIONS, "/**"))
                .requestMatchers(new AntPathRequestMatcher("/h2-console/**"))
                .requestMatchers(new AntPathRequestMatcher("/actuator/**"));
    }
}
