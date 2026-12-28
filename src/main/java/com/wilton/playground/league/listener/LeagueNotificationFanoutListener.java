package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.event.WaitlistPromotedEvent;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.event.InvitationAcceptedEvent;
import com.wilton.playground.league.shared.event.InvitationDeclinedEvent;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.event.InviteLinkRedeemedEvent;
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
        if (event.inviteeUserId() == null) {
            return;
        }
        publish(
                "invitation " + event.invitationId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.INVITATION_RECEIVED,
                        Set.of(event.inviteeUserId()),
                        event.invitedById(),
                        Map.of("invitationId", event.invitationId(), "inviterId", event.invitedById())));
    }

    @ApplicationModuleListener
    public void on(InvitationAcceptedEvent event) {
        publish(
                "invitation " + event.invitationId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.INVITATION_ACCEPTED,
                        Set.of(event.invitedById()),
                        event.acceptedByUserId(),
                        Map.of("invitationId", event.invitationId(), "accepterId", event.acceptedByUserId())));
    }

    @ApplicationModuleListener
    public void on(InvitationDeclinedEvent event) {
        publish(
                "invitation " + event.invitationId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.INVITATION_DECLINED,
                        Set.of(event.invitedById()),
                        event.declinedByUserId(),
                        Map.of("invitationId", event.invitationId(), "declinerId", event.declinedByUserId())));
    }

    @ApplicationModuleListener
    public void on(InviteLinkRedeemedEvent event) {
        publish(
                "invite link " + event.inviteLinkId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.INVITE_LINK_REDEEMED,
                        Set.of(event.createdById()),
                        event.redeemedByUserId(),
                        Map.of("inviteLinkId", event.inviteLinkId(), "redeemerId", event.redeemedByUserId())));
    }

    @ApplicationModuleListener
    public void on(LeagueMembershipChangedEvent event) {
        Map<String, Object> tokens = withActor("leagueId", event.leagueId(), event.actorUserId());
        List<CreateNotificationRequest> requests = new ArrayList<>(requests(
                event.eventId(),
                NotificationTemplate.LEAGUE_MEMBER_ADDED,
                event.added().stream()
                        .map(LeagueMembershipChangedEvent.MembershipAdded::userId)
                        .toList(),
                event.actorUserId(),
                tokens));
        requests.addAll(requests(
                event.eventId(),
                NotificationTemplate.LEAGUE_MEMBER_REMOVED,
                event.removedUserIds(),
                event.actorUserId(),
                tokens));
        publish("league " + event.leagueId(), requests);
    }

    @ApplicationModuleListener
    public void on(GroupMembershipChangedEvent event) {
        Map<String, Object> tokens = withActor("groupId", event.groupId(), event.actorUserId());
        List<CreateNotificationRequest> requests = new ArrayList<>(requests(
                event.eventId(),
                NotificationTemplate.GROUP_MEMBER_ADDED,
                event.added().stream()
                        .map(GroupMembershipChangedEvent.MembershipAdded::userId)
                        .toList(),
                event.actorUserId(),
                tokens));
        requests.addAll(requests(
                event.eventId(),
                NotificationTemplate.GROUP_MEMBER_REMOVED,
                event.removedUserIds(),
                event.actorUserId(),
                tokens));
        publish("group " + event.groupId(), requests);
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
                        recipients.leagueMembers(event.leagueId()),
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
                        recipients.leagueMembers(event.leagueId()),
                        event.changedById(),
                        Map.of(
                                "seasonId", event.seasonId(),
                                "previousStatus", event.previousStatus().name(),
                                "newStatus", event.newStatus().name())));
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
    public void on(GameRescheduledEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESCHEDULED,
                        recipients.gameRosters(event.gameId()),
                        event.rescheduledById(),
                        Map.of(
                                "gameId", event.gameId(),
                                "previousStartDate", event.oldStartDate().toString())));
    }

    @ApplicationModuleListener
    public void on(GameCancelledEvent event) {
        if (event.leagueId() == null) {
            return;
        }
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_CANCELLED,
                        recipients.gameRosters(event.gameId()),
                        event.actorId(),
                        Map.of("gameId", event.gameId())));
    }

    @ApplicationModuleListener
    public void on(GameForfeitedEvent event) {
        Set<Long> recipientIds = new HashSet<>(recipients.gameRosters(event.gameId()));
        recipientIds.addAll(recipients.gameCaptains(event.gameId()));
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_FORFEITED,
                        recipientIds,
                        event.forfeitedById(),
                        Map.of("gameId", event.gameId())));
    }

    @ApplicationModuleListener
    public void on(WaitlistPromotedEvent event) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("seriesId", event.seriesId());
        tokens.put("occurrenceDate", event.localOccurrenceDate().toString());
        if (event.gameId() != null) {
            tokens.put("gameId", event.gameId());
        }
        publish(
                "series " + event.seriesId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.RSVP_WAITLIST_PROMOTED,
                        Set.of(event.userId()),
                        null,
                        tokens));
    }

    @ApplicationModuleListener
    public void on(GameIssueReportedEvent event) {
        Set<Long> recipientIds = new HashSet<>(recipients.gameManagers(event.gameId()));
        if (event.leagueId() != null) {
            recipientIds.addAll(recipients.leagueAdmins(event.leagueId()));
        } else if (event.groupId() != null) {
            recipientIds.addAll(recipients.groupAdmins(event.groupId()));
        }
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        tokens.put("reporterId", event.reporterUserId());
        tokens.put("concernType", event.concernType().name());
        if (event.note() != null) {
            tokens.put("note", event.note());
        }
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_ISSUE_REPORTED,
                        recipientIds,
                        event.reporterUserId(),
                        tokens));
    }

    @ApplicationModuleListener
    public void on(GameResultReportedEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_REPORTED,
                        recipients.gameCaptains(event.gameId()),
                        event.reportedById(),
                        Map.of("gameId", event.gameId(), "reporterId", event.reportedById())));
    }

    @ApplicationModuleListener
    public void on(GameResultConfirmedEvent event) {
        Set<Long> recipientIds = new HashSet<>(recipients.gameRosters(event.gameId()));
        recipientIds.addAll(recipients.leagueAdmins(event.leagueId()));
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_CONFIRMED,
                        recipientIds,
                        event.confirmedById(),
                        Map.of("gameId", event.gameId(), "confirmerId", event.confirmedById())));
    }

    @ApplicationModuleListener
    public void on(GameResultDisputedEvent event) {
        Set<Long> recipientIds = new HashSet<>(recipients.leagueAdmins(event.leagueId()));
        recipientIds.add(event.reportedById());
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        tokens.put("disputedById", event.disputedById());
        if (event.note() != null) {
            tokens.put("note", event.note());
        }
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_DISPUTED,
                        recipientIds,
                        event.disputedById(),
                        tokens));
    }

    @ApplicationModuleListener
    public void on(GameResultVoidedEvent event) {
        publish(
                "game " + event.gameId(),
                requests(
                        event.eventId(),
                        NotificationTemplate.GAME_RESULT_VOIDED,
                        recipients.gameCaptains(event.gameId()),
                        event.actorId(),
                        Map.of("gameId", event.gameId(), "voidedById", event.actorId(), "reason", event.reason())));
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
        return targets.stream()
                .map(recipientId -> new CreateNotificationRequest(causeId, template, recipientId, tokens))
                .toList();
    }

    private void publish(String source, List<CreateNotificationRequest> requests) {
        log.debug("Fan-out for {}: {} notification(s)", source, requests.size());
        if (requests.isEmpty()) {
            return;
        }
        notificationPublisher.publish(requests);
    }
}
