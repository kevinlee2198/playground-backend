package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.FriendRequestAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FriendRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import org.springframework.core.convert.converter.Converter;

public class NotificationToNotificationGraphQLDto implements Converter<Notification, NotificationGraphQLDto> {
    @Override
    public NotificationGraphQLDto convert(Notification source) {
        return switch (source.getTemplate()) {
            case FRIEND_REQUEST_RECEIVED -> {
                FriendRequestReceivedNotificationGraphQLDto dto = new FriendRequestReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object senderId = source.getTokenMap().get("senderId");
                dto.setSenderId(senderId != null ? senderId.toString() : null);
                yield dto;
            }
            case FRIEND_REQUEST_ACCEPTED -> {
                FriendRequestAcceptedNotificationGraphQLDto dto = new FriendRequestAcceptedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object accepterId = source.getTokenMap().get("accepterId");
                dto.setAccepterId(accepterId != null ? accepterId.toString() : null);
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
                dto.setInviterId(inviterId != null ? inviterId.toString() : null);
                dto.setInvitationId(((Number) source.getTokenMap().get("invitationId")).longValue());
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
