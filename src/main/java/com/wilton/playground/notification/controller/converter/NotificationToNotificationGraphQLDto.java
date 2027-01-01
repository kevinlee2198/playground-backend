package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.AthleteCannotComeNotificationGraphQLDto;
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
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NameTakenNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.PlaceFreeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReportDecidedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerLeftNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.YourAnswerChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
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
            case REPORT_DECIDED -> {
                ReportDecidedNotificationGraphQLDto dto = new ReportDecidedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setActionTaken((Boolean) source.getTokenMap().get("actionTaken"));
                yield dto;
            }
            case INVITATION_RECEIVED -> {
                InvitationReceivedNotificationGraphQLDto dto = new InvitationReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setInvitationId(longOrNull(source, "invitationId"));
                dto.setCommunityId(longOrNull(source, "communityId"));
                dto.setInviterId(longOrNull(source, "inviterId"));
                yield dto;
            }
            case MEMBER_JOINED -> {
                MemberJoinedNotificationGraphQLDto dto = new MemberJoinedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setCommunityId(longOrNull(source, "communityId"));
                dto.setUserId(longOrNull(source, "userId"));
                yield dto;
            }
            case MEMBER_REMOVED -> {
                MemberRemovedNotificationGraphQLDto dto = new MemberRemovedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setCommunityId(longOrNull(source, "communityId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case NAME_TAKEN -> {
                NameTakenNotificationGraphQLDto dto = new NameTakenNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setCommunityId(longOrNull(source, "communityId"));
                dto.setMemberId(longOrNull(source, "memberId"));
                dto.setActorId(longOrNull(source, "actorId"));
                yield dto;
            }
            case TEAM_PLAYER_JOINED -> teamPlayer(new TeamPlayerJoinedNotificationGraphQLDto(), source);
            case TEAM_PLAYER_LEFT -> teamPlayer(new TeamPlayerLeftNotificationGraphQLDto(), source);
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
            case GAME_RESUMED -> {
                GameResumedNotificationGraphQLDto dto = new GameResumedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAMES_CHANGED -> {
                GamesChangedNotificationGraphQLDto dto = new GamesChangedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGroupId(longOrNull(source, "groupId"));
                dto.setSeasonId(longOrNull(source, "seasonId"));
                dto.setChange(stringOrNull(source, "change"));
                dto.setGameIds(gameIds(source));
                String toDate = stringOrNull(source, "toDate");
                dto.setToDate(toDate != null ? LocalDate.parse(toDate) : null);
                dto.setReason(stringOrNull(source, "reason"));
                dto.setActorId(longOrNull(source, "actorId"));
                dto.setNewSeriesId(longOrNull(source, "newSeriesId"));
                yield dto;
            }
            case YOUR_ANSWER_CHANGED -> {
                YourAnswerChangedNotificationGraphQLDto dto = new YourAnswerChangedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameIds(gameIds(source));
                dto.setAnswer(GameAnswer.valueOf(stringOrNull(source, "answer")));
                dto.setChangedById(longOrNull(source, "changedById"));
                yield dto;
            }
            case PLACE_FREE -> {
                PlaceFreeNotificationGraphQLDto dto = new PlaceFreeNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case ATHLETE_CANNOT_COME -> {
                AthleteCannotComeNotificationGraphQLDto dto = new AthleteCannotComeNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setUserId(longOrNull(source, "userId"));
                yield dto;
            }
            case GAME_FORFEITED -> {
                GameForfeitedNotificationGraphQLDto dto = new GameForfeitedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_QUESTION -> {
                GameQuestionNotificationGraphQLDto dto = new GameQuestionNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_REMINDER -> {
                GameReminderNotificationGraphQLDto dto = new GameReminderNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                yield dto;
            }
            case GAME_ISSUE_REPORTED -> {
                GameIssueReportedNotificationGraphQLDto dto = new GameIssueReportedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setReporterId(longOrNull(source, "reporterId"));
                dto.setConcernType(stringOrNull(source, "concernType"));
                dto.setLeagueTeamId(longOrNull(source, "leagueTeamId"));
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
            case GAME_RESULT_REOPENED -> {
                GameResultReopenedNotificationGraphQLDto dto = new GameResultReopenedNotificationGraphQLDto();
                setCommonFields(dto, source);
                dto.setGameId(longOrNull(source, "gameId"));
                dto.setReopenedById(longOrNull(source, "reopenedById"));
                dto.setReason(stringOrNull(source, "reason"));
                yield dto;
            }
        };
    }

    private static NotificationGraphQLDto teamPlayer(TeamPlayerNotificationGraphQLDto dto, Notification source) {
        setCommonFields(dto, source);
        dto.setTeamPlayerId(longOrNull(source, "teamPlayerId"));
        dto.setActorId(longOrNull(source, "actorId"));
        return dto;
    }

    /** JSONB numbers come back as Integer or Long depending on magnitude. */
    private static Long longOrNull(Notification source, String key) {
        Object value = source.getTokenMap().get(key);
        return value != null ? ((Number) value).longValue() : null;
    }

    private static List<Long> gameIds(Notification source) {
        return ((Collection<?>) source.getTokenMap().get("gameIds"))
                .stream().map(id -> ((Number) id).longValue()).toList();
    }

    private static String stringOrNull(Notification source, String key) {
        Object value = source.getTokenMap().get(key);
        return value != null ? value.toString() : null;
    }

    private static void setCommonFields(NotificationGraphQLDto dto, Notification source) {
        dto.setId(source.getId());
        dto.setRead(source.isRead());
        dto.setCreatedDate(source.getCreatedDate());
    }
}
