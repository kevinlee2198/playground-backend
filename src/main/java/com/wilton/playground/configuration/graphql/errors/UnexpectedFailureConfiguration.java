package com.wilton.playground.configuration.graphql.errors;

import java.util.List;
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

@Configuration(proxyBeanMethods = false)
class UnexpectedFailureConfiguration {

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public GraphQlSourceBuilderCustomizer unexpectedFailuresLast() {
        UnexpectedFailureResolver unexpected = new UnexpectedFailureResolver();
        return builder -> builder.exceptionResolvers(List.of(new RefusedInputResolver(), unexpected))
                .subscriptionExceptionResolvers(List.of(unexpected));
    }
}
