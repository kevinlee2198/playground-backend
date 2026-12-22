package com.wilton.playground.integration;

import io.micrometer.context.ContextRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webtestclient.autoconfigure.WebTestClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.reactive.function.client.ClientRequest;

@TestConfiguration(proxyBeanMethods = false)
class StatementCounter {

    private static final String HEADER = "X-Statement-Count";
    private static final ThreadLocal<Measurement> CURRENT = new ThreadLocal<>();
    private static final Map<String, Measurement> OPEN = new ConcurrentHashMap<>();

    static {
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        StatementCounter.class.getName(), CURRENT::get, CURRENT::set, CURRENT::remove);
    }

    private record Measurement(String id, AtomicLong statements) {}

    static long preparedStatements(Runnable call) {
        Measurement measurement = new Measurement(UUID.randomUUID().toString(), new AtomicLong());
        OPEN.put(measurement.id(), measurement);
        CURRENT.set(measurement);
        try {
            call.run();
        } finally {
            CURRENT.remove();
            OPEN.remove(measurement.id());
        }
        return measurement.statements().get();
    }

    private static String count(String sql) {
        Measurement measurement = CURRENT.get();
        if (measurement != null) {
            measurement.statements().incrementAndGet();
        }
        return sql;
    }

    @Bean
    HibernatePropertiesCustomizer statementCountingInspector() {
        StatementInspector inspector = StatementCounter::count;
        return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, inspector);
    }

    @Bean
    WebTestClientBuilderCustomizer statementCountingHeader() {
        return builder -> builder.filter((request, next) -> {
            Measurement measurement = CURRENT.get();
            if (measurement == null) {
                return next.exchange(request);
            }
            return next.exchange(
                    ClientRequest.from(request).header(HEADER, measurement.id()).build());
        });
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> statementCountingScope() {
        FilterRegistrationBean<OncePerRequestFilter> registration =
                new FilterRegistrationBean<>(new OncePerRequestFilter() {
                    @Override
                    protected boolean shouldNotFilterAsyncDispatch() {
                        return false;
                    }

                    @Override
                    protected void doFilterInternal(
                            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                            throws ServletException, IOException {
                        String id = request.getHeader(HEADER);
                        Measurement measurement = id == null ? null : OPEN.get(id);
                        if (measurement == null) {
                            chain.doFilter(request, response);
                            return;
                        }
                        CURRENT.set(measurement);
                        try {
                            chain.doFilter(request, response);
                        } finally {
                            CURRENT.remove();
                        }
                    }
                });
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
