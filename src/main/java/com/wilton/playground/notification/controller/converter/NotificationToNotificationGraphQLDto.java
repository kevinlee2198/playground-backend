package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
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
import com.wilton.playground.notification.controller.dto.GroupMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationDeclinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InviteLinkRedeemedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.RsvpWaitlistPromotedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import java.time.Instant;
import java.time.LocalDate;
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
            case ADDED_TO_GAME -> {
                AddedToGameNotificationGraphQLDto dto = new AddedToGameNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setActorId(longOrNull(source, "actorId"));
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
            case INVITATION_RECEIVED -> {
                InvitationReceivedNotificationGraphQLDto dto = new InvitationReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setInvitationId(longOrNull(source, "invitationId"));
                dto.setInviterId(longOrNull(source, "inviterId"));
                yield dto;
            }
            case INVITATION_ACCEPTED -> {
                InvitationAcceptedNotificationGraphQLDto dto = new InvitationAcceptedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setInvitationId(longOrNull(source, "invitationId"));
                dto.setAccepterId(longOrNull(source, "accepterId"));
                yield dto;
            }
            case INVITATION_DECLINED -> {
                InvitationDeclinedNotificationGraphQLDto dto = new InvitationDeclinedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setInvitationId(longOrNull(source, "invitationId"));
                dto.setDeclinerId(longOrNull(source, "declinerId"));
                yield dto;
            }
            case INVITE_LINK_REDEEMED -> {
                InviteLinkRedeemedNotificationGraphQLDto dto = new InviteLinkRedeemedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setInviteLinkId(longOrNull(source, "inviteLinkId"));
                dto.setRedeemerId(longOrNull(source, "redeemerId"));
                yield dto;
            }
            case LEAGUE_MEMBER_ADDED -> {
                LeagueMemberAddedNotificationGraphQLDto dto = new LeagueMemberAddedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setLeagueId(longOrNull(source, "leagueId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case GROUP_MEMBER_ADDED -> {
                GroupMemberAddedNotificationGraphQLDto dto = new GroupMemberAddedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGroupId(longOrNull(source, "groupId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case LEAGUE_MEMBER_REMOVED -> {
                LeagueMemberRemovedNotificationGraphQLDto dto = new LeagueMemberRemovedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setLeagueId(longOrNull(source, "leagueId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case GROUP_MEMBER_REMOVED -> {
                GroupMemberRemovedNotificationGraphQLDto dto = new GroupMemberRemovedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGroupId(longOrNull(source, "groupId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case LEAGUE_ARCHIVED -> {
                LeagueArchivedNotificationGraphQLDto dto = new LeagueArchivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setLeagueId(longOrNull(source, "leagueId"));
                dto.setActorId(longOrNull(source, "actorId"));
                Long cancelledGameCount = longOrNull(source, "cancelledGameCount");
                dto.setCancelledGameCount(cancelledGameCount != null ? cancelledGameCount.intValue() : 0);
                yield dto;
            }
            case SEASON_STATUS_CHANGED -> {
                SeasonStatusChangedNotificationGraphQLDto dto = new SeasonStatusChangedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setSeasonId(longOrNull(source, "seasonId"));
                dto.setPreviousStatus(stringOrNull(source, "previousStatus"));
                dto.setNewStatus(stringOrNull(source, "newStatus"));
                yield dto;
            }
            case GAME_SCHEDULED -> {
                GameScheduledNotificationGraphQLDto dto = new GameScheduledNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_RESCHEDULED -> {
                GameRescheduledNotificationGraphQLDto dto = new GameRescheduledNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                String previousStartDate = stringOrNull(source, "previousStartDate");
                dto.setPreviousStartDate(previousStartDate != null ? Instant.parse(previousStartDate) : null);
                yield dto;
            }
            case GAME_CANCELLED -> {
                GameCancelledNotificationGraphQLDto dto = new GameCancelledNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_FORFEITED -> {
                GameForfeitedNotificationGraphQLDto dto = new GameForfeitedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_SERIES_OCCURRENCE_UPCOMING -> {
                GameSeriesOccurrenceUpcomingNotificationGraphQLDto dto =
                        new GameSeriesOccurrenceUpcomingNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setSeriesId(longOrNull(source, "seriesId"));
                dto.setOccurrenceDate(dateOrNull(source, "occurrenceDate"));
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_SERIES_OCCURRENCE_REMINDER -> {
                GameSeriesOccurrenceReminderNotificationGraphQLDto dto =
                        new GameSeriesOccurrenceReminderNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setSeriesId(longOrNull(source, "seriesId"));
                dto.setOccurrenceDate(dateOrNull(source, "occurrenceDate"));
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_REMINDER -> {
                GameReminderNotificationGraphQLDto dto = new GameReminderNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case RSVP_WAITLIST_PROMOTED -> {
                RsvpWaitlistPromotedNotificationGraphQLDto dto = new RsvpWaitlistPromotedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setSeriesId(longOrNull(source, "seriesId"));
                String occurrenceDate = stringOrNull(source, "occurrenceDate");
                dto.setOccurrenceDate(occurrenceDate != null ? LocalDate.parse(occurrenceDate) : null);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_ISSUE_REPORTED -> {
                GameIssueReportedNotificationGraphQLDto dto = new GameIssueReportedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setReporterId(longOrNull(source, "reporterId"));
                dto.setConcernType(stringOrNull(source, "concernType"));
                dto.setNote(stringOrNull(source, "note"));
                yield dto;
            }
            case GAME_RESULT_REPORTED -> {
                GameResultReportedNotificationGraphQLDto dto = new GameResultReportedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setReporterId(longOrNull(source, "reporterId"));
                yield dto;
            }
            case GAME_RESULT_CONFIRMED -> {
                GameResultConfirmedNotificationGraphQLDto dto = new GameResultConfirmedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setConfirmerId(longOrNull(source, "confirmerId"));
                yield dto;
            }
            case GAME_RESULT_DISPUTED -> {
                GameResultDisputedNotificationGraphQLDto dto = new GameResultDisputedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setDisputedById(longOrNull(source, "disputedById"));
                dto.setNote(stringOrNull(source, "note"));
                yield dto;
            }
            case GAME_RESULT_VOIDED -> {
                GameResultVoidedNotificationGraphQLDto dto = new GameResultVoidedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setVoidedById(longOrNull(source, "voidedById"));
                dto.setReason(stringOrNull(source, "reason"));
                yield dto;
            }
        };
    }

    /** JSONB numbers come back as Integer or Long depending on magnitude. */
    private static Long longOrNull(Notification source, String key) {
        Object value = source.getTokenMap().get(key);
        return value != null ? ((Number) value).longValue() : null;
    }

    private static String stringOrNull(Notification source, String key) {
        Object value = source.getTokenMap().get(key);
        return value != null ? value.toString() : null;
    }

    private static LocalDate dateOrNull(Notification source, String key) {
        String value = stringOrNull(source, key);
        return value != null ? LocalDate.parse(value) : null;
    }

    private static void setCommonFields(NotificationGraphQLDto dto, Notification source) {
        dto.setId(source.getId());
        dto.setRead(source.isRead());
        dto.setCreatedDate(source.getCreatedDate());
    }
}
