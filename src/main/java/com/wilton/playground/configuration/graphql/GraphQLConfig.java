package com.wilton.playground.configuration.graphql;

import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.event.BasketballStatsSavedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameCancelledEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameEndedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantRemovedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsFinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsUnfinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameScoreUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameCancelledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameRescheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultDisputedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultVoidedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameSeriesOccurrenceReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameSeriesOccurrenceUpcomingNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationDeclinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InviteLinkRedeemedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberLeftChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.RsvpWaitlistPromotedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageDeletedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageUpdatedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberAddedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberRemovedEventGraphQLDto;
import com.wilton.playground.resource.controller.dto.FileResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import graphql.ExecutionInput;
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
                        "ParticipantMetadata",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case BaseballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BaseballParticipantMetadata");
                                case BasketballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BasketballParticipantMetadata");
                                case FootballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FootballParticipantMetadata");
                                case TennisParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TennisParticipantMetadata");
                                case PickleballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("PickleballParticipantMetadata");
                                case VolleyballParticipantMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("VolleyballParticipantMetadata");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "GameMetadata",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case BaseballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BaseballGameMetadata");
                                case BasketballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BasketballGameMetadata");
                                case FootballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FootballGameMetadata");
                                case TennisGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TennisGameMetadata");
                                case PickleballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("PickleballGameMetadata");
                                case VolleyballGameMetadataGraphQLDto ignored ->
                                    env.getSchema().getObjectType("VolleyballGameMetadata");
                                case null, default -> null;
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
                                case GameStartedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameStartedEvent");
                                case GameEndedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameEndedEvent");
                                case GameResultsFinalizedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultsFinalizedEvent");
                                case GameResultsUnfinalizedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultsUnfinalizedEvent");
                                case GameResultChangedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultChangedEvent");
                                case GameCancelledEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameCancelledEvent");
                                case GameScoreUpdatedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameScoreUpdatedEvent");
                                case GameParticipantAddedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameParticipantAddedEvent");
                                case GameParticipantRemovedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameParticipantRemovedEvent");
                                case TeamRosterUpdatedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("TeamRosterUpdatedEvent");
                                case GameUpdatedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameUpdatedEvent");
                                case BasketballStatsSavedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("BasketballStatsSavedEvent");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "ChatEvent",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case ChatMessageSentEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageSentEvent");
                                case ChatMessageUpdatedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageUpdatedEvent");
                                case ChatMessageDeletedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageDeletedEvent");
                                case ChatRoomMemberAddedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatRoomMemberAddedEvent");
                                case ChatRoomMemberRemovedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatRoomMemberRemovedEvent");
                                case null, default -> null;
                            };
                        }))
                .type(
                        "ChatMessageEvent",
                        typeWiring -> typeWiring.typeResolver(env -> {
                            Object javaObject = env.getObject();
                            return switch (javaObject) {
                                case ChatMessageSentEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageSentEvent");
                                case ChatMessageUpdatedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageUpdatedEvent");
                                case ChatMessageDeletedEventGraphQLDto ignored ->
                                    env.getSchema().getObjectType("ChatMessageDeletedEvent");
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
                                case FileResourceGraphQLDto ignored ->
                                    env.getSchema().getObjectType("FileResource");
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
                                case InvitationReceivedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("InvitationReceivedNotification");
                                case InvitationAcceptedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("InvitationAcceptedNotification");
                                case InvitationDeclinedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("InvitationDeclinedNotification");
                                case InviteLinkRedeemedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("InviteLinkRedeemedNotification");
                                case LeagueMemberAddedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("LeagueMemberAddedNotification");
                                case GroupMemberAddedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GroupMemberAddedNotification");
                                case LeagueMemberRemovedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("LeagueMemberRemovedNotification");
                                case GroupMemberRemovedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GroupMemberRemovedNotification");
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
                                case GameForfeitedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameForfeitedNotification");
                                case GameSeriesOccurrenceUpcomingNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameSeriesOccurrenceUpcomingNotification");
                                case GameSeriesOccurrenceReminderNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameSeriesOccurrenceReminderNotification");
                                case GameReminderNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameReminderNotification");
                                case RsvpWaitlistPromotedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("RsvpWaitlistPromotedNotification");
                                case GameIssueReportedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameIssueReportedNotification");
                                case GameResultReportedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultReportedNotification");
                                case GameResultConfirmedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultConfirmedNotification");
                                case GameResultDisputedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultDisputedNotification");
                                case GameResultVoidedNotificationGraphQLDto ignored ->
                                    env.getSchema().getObjectType("GameResultVoidedNotification");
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
