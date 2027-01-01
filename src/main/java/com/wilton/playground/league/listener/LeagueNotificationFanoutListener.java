package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.dto.event.GameForfeitedEvent;
import com.wilton.playground.core.service.dto.event.GameResultConfirmedEvent;
import com.wilton.playground.core.service.dto.event.GameResultDisputedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReopenedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.SeasonGamesChangedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.event.TeamPlayerChanged;
import com.wilton.playground.league.competition.event.TeamPlayerChanged.Change;
import com.wilton.playground.league.competition.event.TeamsCopiedEvent;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.league.shared.event.NameTaken;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class LeagueNotificationFanoutListener {
    private static final Logger log = LoggerFactory.getLogger(LeagueNotificationFanoutListener.class);

    private final NotificationRecipients recipients;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    LeagueNotificationFanoutListener(NotificationRecipients recipients, NotificationPublisher notificationPublisher) {
        this.recipients = recipients;
        this.notificationPublisher = notificationPublisher;
    }

    @ApplicationModuleListener
    public void on(InvitationSentEvent event) {
        publish(
                "invitation " + event.invitationId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.INVITATION_RECEIVED,
                        Set.of(event.inviteeUserId()),
                        event.invitedById(),
                        Map.of(
                                "invitationId",
                                event.invitationId(),
                                "communityId",
                                event.communityId(),
                                "inviterId",
                                event.invitedById())));
    }

    @ApplicationModuleListener
    public void on(MembershipChanged event) {
        if (event.joined()) {
            tellWhoLetThemIn(event);
        } else if (event.ended()) {
            tellWhoWasRemoved(event);
        }
    }

    private void tellWhoLetThemIn(MembershipChanged event) {
        if (event.actorUserId() == null
                || !recipients.whoeverRuns(event.communityId()).contains(event.actorUserId())) {
            return;
        }
        publish(
                event.kind() + " " + event.communityId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.MEMBER_JOINED,
                        Set.of(event.actorUserId()),
                        event.userId(),
                        Map.of("communityId", event.communityId(), "userId", event.userId())));
    }

    private void tellWhoWasRemoved(MembershipChanged event) {
        publish(
                event.kind() + " " + event.communityId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.MEMBER_REMOVED,
                        Set.of(event.userId()),
                        event.actorUserId(),
                        withActor("communityId", event.communityId(), event.actorUserId())));
    }

    @ApplicationModuleListener
    public void on(NameTaken event) {
        Set<Long> recipientIds = new HashSet<>();
        for (Long teamId : event.teamIds()) {
            recipientIds.addAll(recipients.whoeverRunsTeam(teamId, event.communityId()));
        }
        if (event.teamIds().isEmpty()) {
            recipientIds.addAll(recipients.whoeverRuns(event.communityId()));
        }
        Map<String, Object> tokens = withActor("communityId", event.communityId(), event.takenByUserId());
        tokens.put("memberId", event.memberId());
        publish(
                "name of member " + event.memberId(),
                requests(
                        event.eventId(), NotificationTemplate.NAME_TAKEN, recipientIds, event.takenByUserId(), tokens));
    }

    @ApplicationModuleListener
    public void on(TeamPlayerChanged event) {
        Set<Long> recipientIds = new HashSet<>(
                event.change() == Change.JOINED_AS_CAPTAIN
                        ? recipients.whoeverRuns(event.leagueId())
                        : recipients.whoeverRunsTeam(event.teamId(), event.leagueId()));
        if (event.userId() != null
                && recipients.communityMembers(event.leagueId()).contains(event.userId())) {
            recipientIds.add(event.userId());
        }
        publish(
                "team " + event.teamId(),
                requests(
                        event.eventId(),
                        event.change() == Change.LEFT
                                ? NotificationTemplate.TEAM_PLAYER_LEFT
                                : NotificationTemplate.TEAM_PLAYER_JOINED,
                        recipientIds,
                        event.actorUserId(),
                        withActor("teamPlayerId", event.teamPlayerId(), event.actorUserId())));
    }

    @ApplicationModuleListener
    public void on(TeamsCopiedEvent event) {
        Set<Long> members = recipients.communityMembers(event.leagueId());
        List<CreateNotificationRequest> requests = event.players().stream()
                .filter(player -> members.contains(player.userId()))
                .flatMap(player -> requests(
                        event.eventId(),
                        NotificationTemplate.TEAM_PLAYER_JOINED,
                        Set.of(player.userId()),
                        event.copiedById(),
                        withActor("teamPlayerId", player.teamPlayerId(), event.copiedById()))
                        .stream())
                .toList();
        publish("teams of league " + event.leagueId(), requests);
    }

    @ApplicationModuleListener
    public void on(LeagueArchivedEvent event) {
        Map<String, Object> tokens = withActor("leagueId", event.leagueId(), event.archivedById());
        tokens.put("cancelledGameCount", event.cancelledGameCount());
        publish(
                "league " + event.leagueId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.LEAGUE_ARCHIVED,
                        recipients.communityMembers(event.leagueId()),
                        event.archivedById(),
                        tokens));
    }

    @ApplicationModuleListener
    public void on(SeasonStatusChangedEvent event) {
        publish(
                "season " + event.seasonId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.SEASON_STATUS_CHANGED,
                        recipients.communityMembers(event.leagueId()),
                        event.changedById(),
                        Map.of(
                                "seasonId", event.seasonId(),
                                "previousStatus", event.previousStatus().name(),
                                "newStatus", event.newStatus().name())));
    }

    @ApplicationModuleListener
    public void on(SeasonGamesChangedEvent event) {
        Map<String, Object> shared = withActor("seasonId", event.seasonId(), event.changedById());
        shared.put("change", event.change().name());
        if (event.reason() != null) {
            shared.put("reason", event.reason());
        }
        if (event.toDate() != null) {
            shared.put("toDate", event.toDate().toString());
        }
        List<CreateNotificationRequest> requests = new ArrayList<>();
        event.gameIdsByUserId().forEach((userId, gameIds) -> {
            Map<String, Object> tokens = new HashMap<>(shared);
            tokens.put("gameIds", gameIds);
            requests.add(
                    new CreateNotificationRequest(event.eventId(), NotificationTemplate.GAMES_CHANGED, userId, tokens));
        });
        publish("games of season " + event.seasonId(), requests);
    }

    @ApplicationModuleListener
    public void on(GameScheduledEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_SCHEDULED,
                        recipients.gameRosters(event.gameId()),
                        event.scheduledById(),
                        Map.of("gameId", event.gameId())));
    }

    @ApplicationModuleListener
    public void on(GameForfeitedEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_FORFEITED,
                        rostersAndCaptains(event.gameId()),
                        event.forfeitedById(),
                        Map.of("gameId", event.gameId())));
    }

    @ApplicationModuleListener
    public void on(GameIssueReportedEvent event) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        tokens.put("reporterId", event.reporterUserId());
        tokens.put("concernType", event.concernType().name());
        if (event.leagueTeamId() != null) {
            tokens.put("leagueTeamId", event.leagueTeamId());
        }
        if (event.note() != null) {
            tokens.put("note", event.note());
        }
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_ISSUE_REPORTED,
                        whoHearsOf(event),
                        event.reporterUserId(),
                        tokens));
    }

    private Set<Long> whoHearsOf(GameIssueReportedEvent event) {
        if (event.concernType() == GameIssueConcernType.TEAM_CANNOT_PLAY) {
            Set<Long> recipientIds = new HashSet<>(recipients.whoeverRuns(event.leagueId()));
            recipientIds.addAll(recipients.gameCaptains(event.gameId()));
            return recipientIds;
        }
        Set<Long> recipientIds = new HashSet<>(recipients.gameManagers(event.gameId()));
        if (event.leagueId() != null) {
            recipientIds.addAll(recipients.communityAdmins(event.leagueId()));
        } else if (event.groupId() != null) {
            recipientIds.addAll(recipients.communityAdmins(event.groupId()));
        }
        return recipientIds;
    }

    @ApplicationModuleListener
    public void on(GameResultReportedEvent event) {
        Set<Long> recipientIds =
                new HashSet<>(recipients.captainsWhoMayConfirm(event.gameId(), event.reportedSideId()));
        if (recipientIds.isEmpty() || event.afterAnObjection()) {
            recipientIds.addAll(recipients.whoeverRuns(event.leagueId()));
        }
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_REPORTED,
                        recipientIds,
                        event.reportedById(),
                        Map.of("gameId", event.gameId(), "reporterId", event.reportedById())));
    }

    @ApplicationModuleListener
    public void on(GameResultConfirmedEvent event) {
        Map<String, Object> tokens = event.confirmedById() == null
                ? Map.of("gameId", event.gameId())
                : Map.of("gameId", event.gameId(), "confirmerId", event.confirmedById());
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_CONFIRMED,
                        rostersAndCaptains(event.gameId()),
                        event.confirmedById(),
                        tokens));
    }

    @ApplicationModuleListener
    public void on(GameResultDisputedEvent event) {
        Set<Long> mayReadTheNote = new HashSet<>(recipients.whoeverRuns(event.leagueId()));
        mayReadTheNote.addAll(recipients.sideCaptains(event.gameId(), event.reportedSideId()));
        Map<String, Object> tokens = Map.of("gameId", event.gameId(), "disputedById", event.disputedById());
        Map<String, Object> tokensWithNote = new HashMap<>(tokens);
        if (event.note() != null) {
            tokensWithNote.put("note", event.note());
        }
        List<CreateNotificationRequest> requests = new ArrayList<>(requests(
                event.eventId(),
                NotificationTemplate.GAME_RESULT_DISPUTED,
                mayReadTheNote,
                event.disputedById(),
                tokensWithNote));
        if (!mayReadTheNote.contains(event.reportedById())) {
            requests.addAll(requests(
                    event.eventId(),
                    NotificationTemplate.GAME_RESULT_DISPUTED,
                    Set.of(event.reportedById()),
                    event.disputedById(),
                    tokens));
        }
        publish("game " + event.gameId(), requests);
    }

    @ApplicationModuleListener
    public void on(GameResultReopenedEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_REOPENED,
                        event.stillAhead()
                                ? rostersAndCaptains(event.gameId())
                                : recipients.gameCaptains(event.gameId()),
                        event.reopenedById(),
                        Map.of(
                                "gameId",
                                event.gameId(),
                                "reopenedById",
                                event.reopenedById(),
                                "reason",
                                event.reason())));
    }

    private Set<Long> rostersAndCaptains(Long gameId) {
        Set<Long> userIds = new HashSet<>(recipients.gameRosters(gameId));
        userIds.addAll(recipients.gameCaptains(gameId));
        return userIds;
    }

    private static Map<String, Object> withActor(String aggregateKey, Long aggregateId, Long actorUserId) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put(aggregateKey, aggregateId);
        if (actorUserId != null) {
            tokens.put("actorId", actorUserId);
        }
        return tokens;
    }

    private static List<CreateNotificationRequest> requests(
            UUID causeId,
            NotificationTemplate template,
            Collection<Long> recipientIds,
            Long actorUserId,
            Map<String, Object> tokens) {
        Set<Long> targets = new HashSet<>(recipientIds);
        if (actorUserId != null) {
            targets.remove(actorUserId);
        }
        return CreateNotificationRequest.forRecipients(causeId, template, targets, tokens);
    }

    private void publish(String source, List<CreateNotificationRequest> requests) {
        log.debug("Fan-out for {}: {} notification(s)", source, requests.size());
        if (requests.isEmpty()) {
            return;
        }
        notificationPublisher.publish(requests);
    }
}
