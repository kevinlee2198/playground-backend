package com.wilton.playground.configuration.graphql;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisParticipantMetadataGraphQLDto;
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
                            return switch (javaObject) {
                                case TeamInstanceGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TeamInstance");
                                case IndividualParticipantGraphQLDto ignored ->
                                    env.getSchema().getObjectType("IndividualParticipant");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "ParticipantMetadata",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case BasketballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BasketballParticipantMetadata");
                                case FootballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FootballParticipantMetadata");
                                case TennisParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TennisParticipantMetadata");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "GameMetadata",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case BasketballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BasketballGameMetadata");
                                case FootballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FootballGameMetadata");
                                case TennisGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TennisGameMetadata");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "ChatMessage",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case TextChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TextChatMessage");
                                case FileChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FileChatMessage");
                                case ImageChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ImageChatMessage");
                                case null, default -> null;
                            };
                        }));
    }
}
