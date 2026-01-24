package com.wilton.playground.configuration.graphql;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.notification.controller.dto.FileChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ImageChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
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
                        }))
                .type(
                        "ChatMessage",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            if (javaObject instanceof TextChatMessageGraphQLDto) {
                                return env.getSchema().getObjectType("TextChatMessage");
                            } else if (javaObject instanceof FileChatMessageGraphQLDto) {
                                return env.getSchema().getObjectType("FileChatMessage");
                            } else if (javaObject instanceof ImageChatMessageGraphQLDto) {
                                return env.getSchema().getObjectType("ImageChatMessage");
                            }
                            return null;
                        }));
    }
}
