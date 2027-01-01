package com.wilton.playground.configuration.graphql;

import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStatsChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.AthleteCannotComeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameCancelledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameQuestionNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameRescheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultDisputedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReopenedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResumedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GamesChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberLeftChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NameTakenNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.PlaceFreeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReportDecidedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerLeftNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.YourAnswerChangedNotificationGraphQLDto;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.VideoResourceGraphQLDto;
import graphql.ExecutionInput;
import graphql.GraphQL;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import graphql.schema.GraphQLScalarType;
import graphql.validation.QueryComplexityLimits;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;

@Configuration
class GraphQLConfig {
    private static final int MAX_QUERY_DEPTH = 17;

    @Bean
    public static BeanPostProcessor strictIdArgumentBinding() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof AnnotatedControllerConfigurer configurer) {
                    configurer.configureBinder(options -> options.conversionService(new StrictIdConversionService()));
                }
                return bean;
            }
        };
    }

    @Bean
    public Instrumentation queryDepthLimit() {
        QueryComplexityLimits limits = QueryComplexityLimits.newLimits()
                .maxDepth(MAX_QUERY_DEPTH)
                .maxFieldsCount(QueryComplexityLimits.DEFAULT_MAX_FIELDS_COUNT)
                .build();
        return new Instrumentation() {
            @Override
            public ExecutionInput instrumentExecutionInput(
                    ExecutionInput input, InstrumentationExecutionParameters parameters, InstrumentationState state) {
                input.getGraphQLContext().put(QueryComplexityLimits.KEY, limits);
                return input;
            }
        };
    }

    @Bean
    public Instrumentation batchLoadsSentLevelByLevel() {
        return new Instrumentation() {
            @Override
            public ExecutionInput instrumentExecutionInput(
                    ExecutionInput input, InstrumentationExecutionParameters parameters, InstrumentationState state) {
                GraphQL.unusualConfiguration(input).dataloaderConfig().enableDataLoaderChaining(true);
                return input;
            }
        };
    }

    @Bean
    public RuntimeWiringConfigurer runtimeWiringConfigurer() {
        return wiringBuilder -> wiringBuilder
                .scalar(GraphQLScalarType.newScalar()
                        .name("DateTime")
                        .description("Custom DateTime scalar type")
                        .coercing(new DateTimeScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("Long")
                        .description("Custom Long scalar type for 64-bit integers")
                        .coercing(new LongScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("Date")
                        .description("Custom Date scalar type (ISO-8601 LocalDate)")
                        .coercing(new DateScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("LocalDateTime")
                        .description("Custom LocalDateTime scalar type (ISO-8601, without a zone)")
                        .coercing(new LocalDateTimeScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("LocalTime")
                        .description("Custom LocalTime scalar type (ISO-8601, without a zone)")
                        .coercing(new LocalTimeScalar())
                        .build())
                .scalar(GraphQLScalarType.newScalar()
                        .name("PositiveInt")
                        .description("Custom Int scalar type for whole numbers above zero")
                        .coercing(new PositiveIntScalar())
                        .build())
                .type(
                        "SideScore",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            SideScoreGraphQLDto score = env.getObject();
                            return switch (score) {
                                case SideScoreGraphQLDto.Points ignored ->
                                    env.getSchema().getObjectType("PointsScore");
                                case SideScoreGraphQLDto.Sets ignored ->
                                    env.getSchema().getObjectType("SetsScore");
                                case SideScoreGraphQLDto.Tennis ignored ->
                                    env.getSchema().getObjectType("TennisScore");
                            };
                        }))
                .type(
                        "ChatRoom",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case DirectMessageChatRoomGraphQLDto ignored ->
                                    env.getSchema().getObjectType("DirectMessageChatRoom");
                                case GroupChatRoomGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GroupChatRoom");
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
                                case MediaChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MediaChatMessage");
                                case MemberJoinedChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberJoinedChatMessage");
                                case MemberLeftChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberLeftChatMessage");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "UserChatMessage",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case TextChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TextChatMessage");
                                case MediaChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MediaChatMessage");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "SystemChatMessage",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case MemberJoinedChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberJoinedChatMessage");
                                case MemberLeftChatMessageGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberLeftChatMessage");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "GameEvent",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case GameSubscriptionStartedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameSubscriptionStartedEvent");
                                case GameChangedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameChangedEvent");
                                case GameStatsChangedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameStatsChangedEvent");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "Resource",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case ImageResourceGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ImageResource");
                                case VideoResourceGraphQLDto ignored ->
                                    env.getSchema().getObjectType("VideoResource");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "Notification",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case NewFollowerNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("NewFollowerNotification");
                                case GameStartedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameStartedNotification");
                                case AddedToGameNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("AddedToGameNotification");
                                case GameInvitationReceivedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameInvitationReceivedNotification");
                                case FollowRequestReceivedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FollowRequestReceivedNotification");
                                case FollowRequestApprovedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FollowRequestApprovedNotification");
                                case ReportDecidedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ReportDecidedNotification");
                                case InvitationReceivedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("InvitationReceivedNotification");
                                case MemberJoinedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberJoinedNotification");
                                case MemberRemovedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("MemberRemovedNotification");
                                case NameTakenNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("NameTakenNotification");
                                case TeamPlayerJoinedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TeamPlayerJoinedNotification");
                                case TeamPlayerLeftNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TeamPlayerLeftNotification");
                                case LeagueArchivedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("LeagueArchivedNotification");
                                case SeasonStatusChangedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("SeasonStatusChangedNotification");
                                case GameScheduledNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameScheduledNotification");
                                case GameRescheduledNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameRescheduledNotification");
                                case GameCancelledNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameCancelledNotification");
                                case GameResumedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResumedNotification");
                                case GamesChangedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GamesChangedNotification");
                                case GameForfeitedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameForfeitedNotification");
                                case GameQuestionNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameQuestionNotification");
                                case GameReminderNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameReminderNotification");
                                case YourAnswerChangedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("YourAnswerChangedNotification");
                                case PlaceFreeNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("PlaceFreeNotification");
                                case AthleteCannotComeNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("AthleteCannotComeNotification");
                                case GameIssueReportedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameIssueReportedNotification");
                                case GameResultReportedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultReportedNotification");
                                case GameResultConfirmedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultConfirmedNotification");
                                case GameResultDisputedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultDisputedNotification");
                                case GameResultReopenedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultReopenedNotification");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "GameMedia",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            if (!(javaObject instanceof GameMediaGraphQLDto dto)) {
                                return null;
                            }
                            return switch (dto.getType()) {
                                case MediaType.IMAGE -> env.getSchema().getObjectType("ImageMedia");
                                case MediaType.VIDEO -> env.getSchema().getObjectType("VideoMedia");
                                case MediaType.LINK -> env.getSchema().getObjectType("LinkMedia");
                            };
                        }));
    }
}
