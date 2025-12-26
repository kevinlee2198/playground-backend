package com.wilton.playground.configuration.graphql;

import graphql.schema.GraphQLScalarType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;

@Configuration
public class GraphQLConfig {
    @Bean
    public RuntimeWiringConfigurer runtimeWiringConfigurer() {
        return wiringBuilder -> wiringBuilder
                .scalar(GraphQLScalarType.newScalar()
                        .name("JSON")
                        .description("Custom JSON scalar type")
                        .coercing(new JsonScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("DateTime")
                        .description("Custom DateTime scalar type")
                        .coercing(new DateTimeScalar())
                        .build());
    }
}
