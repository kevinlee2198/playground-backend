package com.wilton.playground.integration;

import io.micrometer.context.ContextRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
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
    private static final List<Queue<Statement>> ON_EVERY_THREAD = new CopyOnWriteArrayList<>();

    static {
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        StatementCounter.class.getName(), CURRENT::get, CURRENT::set, CURRENT::remove);
    }

    private record Measurement(String id, Queue<Statement> statements) {}

    record Statement(String thread, String sql) {

        @Override
        public String toString() {
            return "[" + thread + "] " + sql;
        }
    }

    record Statements(List<Statement> statements) {

        long count() {
            return statements.size();
        }

        @Override
        public String toString() {
            return statements.size() + " statements"
                    + statements.stream().map(statement -> "\n  " + statement).collect(Collectors.joining());
        }
    }

    static Statements preparedStatements(Runnable call) {
        Measurement measurement = new Measurement(UUID.randomUUID().toString(), new ConcurrentLinkedQueue<>());
        OPEN.put(measurement.id(), measurement);
        CURRENT.set(measurement);
        try {
            call.run();
        } finally {
            CURRENT.remove();
            OPEN.remove(measurement.id());
        }
        return new Statements(List.copyOf(measurement.statements()));
    }

    static Statements statementsOnEveryThread(Runnable call) {
        Queue<Statement> statements = new ConcurrentLinkedQueue<>();
        ON_EVERY_THREAD.add(statements);
        try {
            call.run();
        } finally {
            ON_EVERY_THREAD.remove(statements);
        }
        return new Statements(List.copyOf(statements));
    }

    private static String record(String sql) {
        if (fetchesABlockOfIds(sql)) {
            return sql;
        }
        Statement statement = new Statement(Thread.currentThread().getName(), sql);
        Measurement measurement = CURRENT.get();
        if (measurement != null) {
            measurement.statements().add(statement);
        }
        ON_EVERY_THREAD.forEach(statements -> statements.add(statement));
        return sql;
    }

    private static boolean fetchesABlockOfIds(String sql) {
        return sql.startsWith("select nextval(");
    }

    @Bean
    HibernatePropertiesCustomizer statementCountingInspector() {
        StatementInspector inspector = StatementCounter::record;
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
