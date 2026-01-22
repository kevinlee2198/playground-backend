package com.wilton.playground.configuration.graphql;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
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
                        .build())
                .type(
                        "GameParticipant",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            if (javaObject instanceof TeamInstanceGraphQLDto) {
                                return env.getSchema().getObjectType("TeamInstance");
                            } else if (javaObject instanceof IndividualParticipantGraphQLDto) {
                                return env.getSchema().getObjectType("IndividualParticipant");
                            }
                            return null;
                        }));
    }
}
