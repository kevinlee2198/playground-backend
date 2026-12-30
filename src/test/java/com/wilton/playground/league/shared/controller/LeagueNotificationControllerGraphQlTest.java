package com.wilton.playground.league.shared.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.notification.controller.TestNotificationControllerConfiguration;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationDeclinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InviteLinkRedeemedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeagueNotificationController.class)
@Import(TestNotificationControllerConfiguration.class)
class LeagueNotificationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameInvitationService gameInvitationService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private FollowRequestRepository followRequestRepository;

    @MockitoBean
    private LeagueService leagueService;

    @MockitoBean
    private GroupService groupService;

    @MockitoBean
    private SeasonRepository seasonRepository;

    @MockitoBean
    private InvitationRepository invitationRepository;

    @MockitoBean
    private InviteLinkRepository inviteLinkRepository;

    private static final Long SEASON_LEAGUE_ID = 30L;
    private static final Set<Long> LEAGUE_IDS = Set.of(10L, SEASON_LEAGUE_ID);
    private static final Set<Long> GROUP_IDS = Set.of(11L);

    private final Set<Long> visibleGameIds = new HashSet<>(Set.of(200L));
    private final Set<Long> existingSeasonIds = new HashSet<>(Set.of(3L));
    private final Set<Long> readableLeagueIds = new HashSet<>(LEAGUE_IDS);
    private final Set<Long> readableGroupIds = new HashSet<>(GROUP_IDS);
    private final Set<Long> existingInvitationIds = new HashSet<>(Set.of(5L));

    private final List<Notification> page = new ArrayList<>();

    @BeforeEach
    void setUp() {
        setAuthentication(TestConstants.principal(1L));

        when(notificationService.getNotifications(any(), any()))
                .thenAnswer(_ -> Window.from(List.copyOf(page), ScrollPosition::offset, false));

        when(playgroundUserService.getUsers(anySet(), any(), any())).thenAnswer(a -> {
            Set<Long> ids = a.getArgument(0);
            List<PlaygroundUser> users = new ArrayList<>();
            for (Long id : ids) {
                PlaygroundUser u = new PlaygroundUser();
                u.setId(id);
                users.add(u);
            }
            return Window.from(users, ScrollPosition::offset, false);
        });
        when(conversionService.convert(any(PlaygroundUser.class), eq(UserGraphQLDto.class)))
                .thenAnswer(a -> {
                    UserGraphQLDto dto = new UserGraphQLDto();
                    dto.setId(((PlaygroundUser) a.getArgument(0)).getId());
                    return dto;
                });

        when(gameService.getGames(anySet(), any(), any())).thenAnswer(a -> {
            Set<Long> ids = a.getArgument(0);
            List<Game> games = new ArrayList<>();
            for (Long id : ids) {
                if (visibleGameIds.contains(id)) {
                    Game g = new Game();
                    g.setId(id);
                    games.add(g);
                }
            }
            return Window.from(games, ScrollPosition::offset, false);
        });
        when(gameGraphQLDtoFactory.createMap(anyCollection())).thenAnswer(a -> {
            Collection<Game> games = a.getArgument(0);
            Map<Long, GameGraphQLDto> map = new HashMap<>();
            for (Game g : games) {
                GameGraphQLDto dto = new GameGraphQLDto();
                dto.setId(g.getId());
                map.put(g.getId(), dto);
            }
            return map;
        });

        when(leagueService.findAllByIds(anyCollection())).thenAnswer(a -> {
            List<League> out = new ArrayList<>();
            for (Long id : (Collection<Long>) a.getArgument(0)) {
                if (LEAGUE_IDS.contains(id)) {
                    out.add(league(id));
                }
            }
            return out;
        });
        when(leagueService.findReadableByIds(anyCollection(), any())).thenAnswer(a -> {
            List<League> out = new ArrayList<>();
            for (Long id : (Collection<Long>) a.getArgument(0)) {
                if (readableLeagueIds.contains(id)) {
                    out.add(league(id));
                }
            }
            return out;
        });
        when(conversionService.convert(any(League.class), eq(LeagueGraphQLDto.class)))
                .thenAnswer(a -> {
                    LeagueGraphQLDto dto = new LeagueGraphQLDto();
                    dto.setId(((League) a.getArgument(0)).getId());
                    return dto;
                });

        when(groupService.findAllByIds(anyCollection())).thenAnswer(a -> {
            List<Group> out = new ArrayList<>();
            for (Long id : (Collection<Long>) a.getArgument(0)) {
                if (GROUP_IDS.contains(id)) {
                    out.add(group(id));
                }
            }
            return out;
        });
        when(groupService.findReadableByIds(anyCollection(), any())).thenAnswer(a -> {
            Map<Long, Group> out = new HashMap<>();
            for (Long id : (Collection<Long>) a.getArgument(0)) {
                if (readableGroupIds.contains(id)) {
                    out.put(id, group(id));
                }
            }
            return out;
        });
        when(conversionService.convert(any(Group.class), eq(GroupGraphQLDto.class)))
                .thenAnswer(a -> {
                    GroupGraphQLDto dto = new GroupGraphQLDto();
                    dto.setId(((Group) a.getArgument(0)).getId());
                    return dto;
                });

        when(seasonRepository.findAllById(anyIterable())).thenAnswer(a -> {
            List<Season> out = new ArrayList<>();
            for (Long id : (Iterable<Long>) a.getArgument(0)) {
                if (existingSeasonIds.contains(id)) {
                    Season s = new Season();
                    s.setId(id);
                    s.setLeagueId(SEASON_LEAGUE_ID);
                    out.add(s);
                }
            }
            return out;
        });
        when(conversionService.convert(any(Season.class), eq(SeasonGraphQLDto.class)))
                .thenAnswer(a -> {
                    SeasonGraphQLDto dto = new SeasonGraphQLDto();
                    dto.setId(((Season) a.getArgument(0)).getId());
                    return dto;
                });

        when(invitationRepository.findAllById(anyIterable())).thenAnswer(a -> {
            List<Invitation> out = new ArrayList<>();
            for (Long id : (Iterable<Long>) a.getArgument(0)) {
                if (existingInvitationIds.contains(id)) {
                    Invitation i = new Invitation();
                    i.setId(id);
                    out.add(i);
                }
            }
            return out;
        });
        when(conversionService.convert(any(Invitation.class), eq(InvitationGraphQLDto.class)))
                .thenAnswer(a -> new InvitationGraphQLDto(
                        ((Invitation) a.getArgument(0)).getId(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));

        when(inviteLinkRepository.findAllById(anyIterable())).thenAnswer(a -> {
            List<InviteLink> out = new ArrayList<>();
            for (Long id : (Iterable<Long>) a.getArgument(0)) {
                InviteLink l = new InviteLink();
                l.setId(id);
                out.add(l);
            }
            return out;
        });
        when(conversionService.convert(any(InviteLink.class), eq(InviteLinkGraphQLDto.class)))
                .thenAnswer(a -> new InviteLinkGraphQLDto(
                        ((InviteLink) a.getArgument(0)).getId(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    @Test
    void notifications_everyLeagueTypeResolvesWithItsLinks() {
        var invitationReceived = new InvitationReceivedNotificationGraphQLDto();
        invitationReceived.setInvitationId(5L);
        invitationReceived.setInviterId(1L);
        add(invitationReceived);

        var invitationAccepted = new InvitationAcceptedNotificationGraphQLDto();
        invitationAccepted.setInvitationId(5L);
        invitationAccepted.setAccepterId(42L);
        add(invitationAccepted);

        var invitationDeclined = new InvitationDeclinedNotificationGraphQLDto();
        invitationDeclined.setInvitationId(5L);
        invitationDeclined.setDeclinerId(42L);
        add(invitationDeclined);

        var linkRedeemed = new InviteLinkRedeemedNotificationGraphQLDto();
        linkRedeemed.setInviteLinkId(6L);
        linkRedeemed.setRedeemerId(42L);
        add(linkRedeemed);

        var leagueRemoved = new MemberRemovedNotificationGraphQLDto();
        leagueRemoved.setCommunityId(10L);
        leagueRemoved.setActorId(1L);
        add(leagueRemoved);

        var groupRemoved = new MemberRemovedNotificationGraphQLDto();
        groupRemoved.setCommunityId(11L);
        add(groupRemoved);

        var seasonChanged = new SeasonStatusChangedNotificationGraphQLDto();
        seasonChanged.setSeasonId(3L);
        seasonChanged.setPreviousStatus("ACTIVE");
        seasonChanged.setNewStatus("COMPLETED");
        add(seasonChanged);

        var scheduled = new GameScheduledNotificationGraphQLDto();
        scheduled.setGameId(200L);
        add(scheduled);

        var forfeited = new GameForfeitedNotificationGraphQLDto();
        forfeited.setGameId(200L);
        add(forfeited);

        var issue = new GameIssueReportedNotificationGraphQLDto();
        issue.setGameId(200L);
        issue.setReporterId(42L);
        issue.setConcernType("INCORRECT_SCORE");
        issue.setNote("Final was 21-19");
        add(issue);

        var reported = new GameResultReportedNotificationGraphQLDto();
        reported.setGameId(200L);
        reported.setReporterId(42L);
        add(reported);

        var confirmed = new GameResultConfirmedNotificationGraphQLDto();
        confirmed.setGameId(200L);
        confirmed.setConfirmerId(43L);
        add(confirmed);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              __typename
                              ... on InvitationReceivedNotification { invitation { id } inviter { id } }
                              ... on InvitationAcceptedNotification { invitation { id } acceptedBy { id } }
                              ... on InvitationDeclinedNotification { invitation { id } declinedBy { id } }
                              ... on InviteLinkRedeemedNotification { inviteLink { id } redeemedBy { id } }
                              ... on MemberRemovedNotification {
                                community { __typename id } communityName removedBy { id }
                              }
                              ... on SeasonStatusChangedNotification { season { id } previousStatus newStatus }
                              ... on GameScheduledNotification { game { id } }
                              ... on GameForfeitedNotification { game { id } }
                              ... on GameIssueReportedNotification { game { id } reporter { id } concernType note }
                              ... on GameResultReportedNotification { game { id } reporter { id } }
                              ... on GameResultConfirmedNotification { game { id } confirmedBy { id } }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("InvitationReceivedNotification")
                .path("notifications.edges[0].node.invitation.id")
                .entity(String.class)
                .isEqualTo("5")
                .path("notifications.edges[0].node.inviter.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("notifications.edges[1].node.acceptedBy.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("notifications.edges[2].node.declinedBy.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("notifications.edges[3].node.inviteLink.id")
                .entity(String.class)
                .isEqualTo("6")
                .path("notifications.edges[3].node.redeemedBy.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("notifications.edges[4].node.__typename")
                .entity(String.class)
                .isEqualTo("MemberRemovedNotification")
                .path("notifications.edges[4].node.community.__typename")
                .entity(String.class)
                .isEqualTo("League")
                .path("notifications.edges[4].node.community.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("notifications.edges[4].node.communityName")
                .entity(String.class)
                .isEqualTo("League 10")
                .path("notifications.edges[4].node.removedBy.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("notifications.edges[5].node.community.__typename")
                .entity(String.class)
                .isEqualTo("Group")
                .path("notifications.edges[5].node.community.id")
                .entity(String.class)
                .isEqualTo("11")
                .path("notifications.edges[5].node.communityName")
                .entity(String.class)
                .isEqualTo("Group 11")
                .path("notifications.edges[5].node.removedBy")
                .valueIsNull()
                .path("notifications.edges[6].node.season.id")
                .entity(String.class)
                .isEqualTo("3")
                .path("notifications.edges[6].node.previousStatus")
                .entity(String.class)
                .isEqualTo("ACTIVE")
                .path("notifications.edges[6].node.newStatus")
                .entity(String.class)
                .isEqualTo("COMPLETED")
                .path("notifications.edges[7].node.game.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("notifications.edges[8].node.__typename")
                .entity(String.class)
                .isEqualTo("GameForfeitedNotification")
                .path("notifications.edges[9].node.reporter.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("notifications.edges[9].node.concernType")
                .entity(String.class)
                .isEqualTo("INCORRECT_SCORE")
                .path("notifications.edges[9].node.note")
                .entity(String.class)
                .isEqualTo("Final was 21-19")
                .path("notifications.edges[10].node.reporter.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("notifications.edges[11].node.confirmedBy.id")
                .entity(String.class)
                .isEqualTo("43");
    }

    @Test
    void notifications_deletedOrFilteredLinksResolveToNullWithoutBreakingThePage() {
        visibleGameIds.clear();
        existingSeasonIds.clear();
        existingInvitationIds.clear();

        var seasonChanged = new SeasonStatusChangedNotificationGraphQLDto();
        seasonChanged.setSeasonId(3L);
        seasonChanged.setPreviousStatus("ACTIVE");
        seasonChanged.setNewStatus("COMPLETED");
        add(seasonChanged);

        var scheduled = new GameScheduledNotificationGraphQLDto();
        scheduled.setGameId(200L);
        add(scheduled);

        var invitationReceived = new InvitationReceivedNotificationGraphQLDto();
        invitationReceived.setInvitationId(5L);
        invitationReceived.setInviterId(1L);
        add(invitationReceived);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              __typename
                              ... on SeasonStatusChangedNotification { season { id } }
                              ... on GameScheduledNotification { game { id } }
                              ... on InvitationReceivedNotification { invitation { id } inviter { id } }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.season")
                .valueIsNull()
                .path("notifications.edges[1].node.game")
                .valueIsNull()
                .path("notifications.edges[2].node.invitation")
                .valueIsNull()
                .path("notifications.edges[2].node.inviter.id")
                .entity(String.class)
                .isEqualTo("1");
    }

    @Test
    void notifications_formerMember_linksAreNull_namesStillResolve() {
        readableLeagueIds.clear();
        readableGroupIds.clear();

        var leagueRemoved = new MemberRemovedNotificationGraphQLDto();
        leagueRemoved.setCommunityId(10L);
        add(leagueRemoved);

        var groupRemoved = new MemberRemovedNotificationGraphQLDto();
        groupRemoved.setCommunityId(11L);
        add(groupRemoved);

        var seasonChanged = new SeasonStatusChangedNotificationGraphQLDto();
        seasonChanged.setSeasonId(3L);
        seasonChanged.setPreviousStatus("ACTIVE");
        seasonChanged.setNewStatus("COMPLETED");
        add(seasonChanged);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              ... on MemberRemovedNotification { community { id } communityName }
                              ... on SeasonStatusChangedNotification { season { id } }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.community")
                .valueIsNull()
                .path("notifications.edges[0].node.communityName")
                .entity(String.class)
                .isEqualTo("League 10")
                .path("notifications.edges[1].node.community")
                .valueIsNull()
                .path("notifications.edges[1].node.communityName")
                .entity(String.class)
                .isEqualTo("Group 11")
                .path("notifications.edges[2].node.season")
                .valueIsNull();
    }

    @Test
    void leagueArchivedNotification_resolvesLeagueNameArchivedByAndCount() {
        var archived = new LeagueArchivedNotificationGraphQLDto();
        archived.setLeagueId(10L);
        archived.setActorId(1L);
        archived.setCancelledGameCount(4);
        add(archived);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              __typename
                              ... on LeagueArchivedNotification {
                                league { id } leagueName archivedBy { id } cancelledGameCount
                              }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedNotification")
                .path("notifications.edges[0].node.league.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("notifications.edges[0].node.leagueName")
                .entity(String.class)
                .isEqualTo("League 10")
                .path("notifications.edges[0].node.archivedBy.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("notifications.edges[0].node.cancelledGameCount")
                .entity(Integer.class)
                .isEqualTo(4);
    }

    @Test
    void leagueArchivedNotification_leagueNullWhenUnreadable_nameStillResolves() {
        readableLeagueIds.clear();

        var archived = new LeagueArchivedNotificationGraphQLDto();
        archived.setLeagueId(10L);
        archived.setActorId(1L);
        add(archived);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              ... on LeagueArchivedNotification { league { id } leagueName cancelledGameCount }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.league")
                .valueIsNull()
                .path("notifications.edges[0].node.leagueName")
                .entity(String.class)
                .isEqualTo("League 10")
                .path("notifications.edges[0].node.cancelledGameCount")
                .entity(Integer.class)
                .isEqualTo(0);
    }

    @Test
    void gameReminderNotification_resolvesItsGame() {
        var gameReminder = new GameReminderNotificationGraphQLDto();
        gameReminder.setGameId(200L);
        add(gameReminder);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 50) {
                            edges { node {
                              __typename
                              ... on GameReminderNotification { game { id } }
                            } }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("GameReminderNotification")
                .path("notifications.edges[0].node.game.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    private static League league(Long id) {
        League league = new League();
        league.setId(id);
        league.setName("League " + id);
        return league;
    }

    private static Group group(Long id) {
        Group group = new Group();
        group.setId(id);
        group.setName("Group " + id);
        return group;
    }

    private void add(NotificationGraphQLDto dto) {
        long id = page.size() + 1L;
        dto.setId(id);
        Notification n = new Notification();
        n.setId(id);
        page.add(n);
        when(conversionService.convert(eq(n), eq(NotificationGraphQLDto.class))).thenReturn(dto);
    }
}
