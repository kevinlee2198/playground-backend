package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import org.springframework.core.convert.converter.Converter;

public class NotificationToNotificationGraphQLDto implements Converter<Notification, NotificationGraphQLDto> {
    @Override
    public NotificationGraphQLDto convert(Notification source) {
        return switch (source.getTemplate()) {
            case NEW_FOLLOWER -> {
                NewFollowerNotificationGraphQLDto dto = new NewFollowerNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object followerId = source.getTokenMap().get("followerId");
                dto.setFollowerId(followerId != null ? ((Number) followerId).longValue() : null);
                yield dto;
            }
            case GAME_STARTED -> {
                GameStartedNotificationGraphQLDto dto = new GameStartedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(((Number) source.getTokenMap().get("gameId")).longValue());
                yield dto;
            }
            case GAME_INVITATION_RECEIVED -> {
                GameInvitationReceivedNotificationGraphQLDto dto = new GameInvitationReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(((Number) source.getTokenMap().get("gameId")).longValue());
                Object inviterId = source.getTokenMap().get("inviterId");
                dto.setInviterId(inviterId != null ? ((Number) inviterId).longValue() : null);
                dto.setInvitationId(((Number) source.getTokenMap().get("invitationId")).longValue());
                yield dto;
            }
            case FOLLOW_REQUEST_RECEIVED -> {
                FollowRequestReceivedNotificationGraphQLDto dto = new FollowRequestReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object requesterId = source.getTokenMap().get("requesterId");
                dto.setRequesterId(requesterId != null ? ((Number) requesterId).longValue() : null);
                Object requestId = source.getTokenMap().get("requestId");
                dto.setRequestId(requestId != null ? ((Number) requestId).longValue() : null);
                yield dto;
            }
            case FOLLOW_REQUEST_APPROVED -> {
                FollowRequestApprovedNotificationGraphQLDto dto = new FollowRequestApprovedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object approverId = source.getTokenMap().get("approverId");
                dto.setApproverId(approverId != null ? ((Number) approverId).longValue() : null);
                yield dto;
            }
        };
    }

    private static void setCommonFields(NotificationGraphQLDto dto, Notification source) {
        dto.setId(source.getId());
        dto.setRead(source.isRead());
        dto.setCreatedDate(source.getCreatedDate());
    }
}
