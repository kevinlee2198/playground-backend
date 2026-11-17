package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.repository.ArchivePreviewCountsRow;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long ORG_ID = 42L;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private LeagueMembershipRepository membershipRepository;

    @Mock
    private InvitationRepository invitationRepository;

    @Mock
    private InviteLinkRepository inviteLinkRepository;

    @Mock
    private SlugGenerationService slugGenerationService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ChatRoomService chatRoomService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameLifecycleService gameLifecycleService;

    @Mock
    private SeasonRepository seasonRepository;

    private LeagueServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueServiceImpl(
                leagueRepository,
                organizationRepository,
                membershipRepository,
                invitationRepository,
                inviteLinkRepository,
                slugGenerationService,
                permissionContext,
                chatRoomService,
                eventPublisher,
                gameResultRepository,
                gameLifecycleService,
                seasonRepository);
        when(leagueRepository.save(any(League.class))).thenAnswer(inv -> {
            League league = inv.getArgument(0);
            if (league.getId() == null) {
                league.setId(99L);
            }
            return league;
        });
        when(leagueRepository.saveAndFlush(any(League.class))).thenAnswer(inv -> inv.getArgument(0));
        when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slugGenerationService.generateSlug(any(), any(), any())).thenReturn("my-league");
        when(organizationRepository.findById(ORG_ID)).thenReturn(Optional.of(organization(null)));
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
    }

    private static Organization organization(Instant archivedAt) {
        Organization org = new Organization();
        org.setId(ORG_ID);
        org.setArchivedAt(archivedAt);
        return org;
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    @Nested
    class CreateLeague {

        @Test
        void happyPath_createsLeagueChatRoomAndAdminMembership() {
            LeagueChatRoom chatRoom = new LeagueChatRoom();
            chatRoom.setId(555L);
            when(chatRoomService.createLeagueChatRoom(anyLong(), anyLong())).thenReturn(chatRoom);

            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

            League result = service.createLeague(request, principal());

            assertThat(result.getId()).isEqualTo(99L);
            assertThat(result.getChatRoomId()).isEqualTo(555L);
            assertThat(result.getStatus()).isEqualTo(LeagueStatus.ACTIVE);

            ArgumentCaptor<LeagueMembership> membershipCaptor = ArgumentCaptor.forClass(LeagueMembership.class);
            verify(membershipRepository).save(membershipCaptor.capture());
            LeagueMembership persistedMembership = membershipCaptor.getValue();
            assertThat(persistedMembership.getRole()).isEqualTo(LeagueRole.ADMIN);
            assertThat(persistedMembership.getUserId()).isEqualTo(CREATOR_ID);
        }

        @Test
        void organizationMissing_throwsOrgNotFound() {
            when(organizationRepository.findById(ORG_ID)).thenReturn(Optional.empty());
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    null);

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(OrganizationNotFoundException.class);

            verify(leagueRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
        }

        @Test
        void createLeague_archivedOrg_orgAdmin_throwsOrganizationArchived_lockAfterCreate() {
            when(organizationRepository.lockArchivedForShare(ORG_ID)).thenReturn(Optional.of(true));
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(OrganizationArchivedException.class)
                    .hasMessage("Organization 42 is archived");

            InOrder order = inOrder(organizationRepository, permissionContext);
            order.verify(organizationRepository).findById(ORG_ID);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CREATE));
            order.verify(organizationRepository).lockArchivedForShare(ORG_ID);
            verify(leagueRepository, never()).save(any());
            verify(membershipRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void createLeague_archivedOrg_nonAdmin_throwsAccessDenied() {
            when(organizationRepository.lockArchivedForShare(ORG_ID)).thenReturn(Optional.of(true));
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verify(organizationRepository, never()).lockArchivedForShare(any());
            verify(leagueRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
        }

        @Test
        void invalidTimezone_throwsInvalidTimezone() {
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID, "My League", SportType.BASKETBALL, null, null, LeagueVisibility.PUBLIC, "Not/A/Zone", null);

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(InvalidTimezoneException.class);

            verify(leagueRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
        }

        @Test
        void chatRoomFailure_rollsBackLeagueInsert() {
            // @Transactional rollback is the Spring container's responsibility — from the service
            // perspective we verify no further DB writes occur after the chat-room failure
            // propagates (the runtime then handles rollback).
            doThrow(new RuntimeException("chat room boom"))
                    .when(chatRoomService)
                    .createLeagueChatRoom(anyLong(), anyLong());

            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("chat room boom");

            verify(membershipRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void schedulableSportWithoutDefaults_throwsGameDefaultsRequired() {
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    null);

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(GameDefaultsRequiredException.class)
                    .satisfies(thrown -> assertThat(((GameDefaultsRequiredException) thrown).getSportType())
                            .isEqualTo(SportType.BASKETBALL));

            verify(leagueRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
        }

        @Test
        void mismatchedDefaultsBranch_throwsGameDefaultsSportMismatch() {
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    new GameDefaults.Tennis(TennisFormat.SINGLES, 3, true));

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(GameDefaultsSportMismatchException.class)
                    .satisfies(thrown -> {
                        GameDefaultsSportMismatchException ex = (GameDefaultsSportMismatchException) thrown;
                        assertThat(ex.getExpectedSport()).isEqualTo(SportType.BASKETBALL);
                        assertThat(ex.getProvidedSport()).isEqualTo(SportType.TENNIS);
                    });

            verify(leagueRepository, never()).save(any());
        }
    }

    private static League league(Long id, LeagueVisibility visibility) {
        League league = new League();
        league.setId(id);
        league.setOrganizationId(ORG_ID);
        league.setSlug("hoops");
        league.setVisibility(visibility);
        return league;
    }

    @Nested
    class UpdateLeague {

        private static final Long LEAGUE_ID = 10L;

        private League stubLeague(LeagueStatus status) {
            League league = league(LEAGUE_ID, LeagueVisibility.UNLISTED);
            league.setName("Hoops");
            league.setStatus(status);
            league.setTimezone("America/New_York");
            league.setVersion(3L);
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
            return league;
        }

        @Test
        void archived_admin_throwsLeagueArchived_afterReadAndUpdate_nothingSaved() {
            League league = stubLeague(LeagueStatus.ARCHIVED);
            UpdateLeagueRequest request = new UpdateLeagueRequest(LEAGUE_ID, "Renamed", null, null, null, 3L);

            assertThatThrownBy(() -> service.updateLeague(request, principal()))
                    .isInstanceOf(LeagueArchivedException.class)
                    .hasMessage("League 10 is archived");

            InOrder order = inOrder(permissionContext);
            order.verify(permissionContext).requireReadable(any(), any(), any());
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            verify(leagueRepository, never()).save(any());
            assertThat(league.getName()).isEqualTo("Hoops");
        }

        @Test
        void archived_emptyPatch_throwsLeagueArchived() {
            stubLeague(LeagueStatus.ARCHIVED);
            UpdateLeagueRequest request = new UpdateLeagueRequest(LEAGUE_ID, null, null, null, null, null);

            assertThatThrownBy(() -> service.updateLeague(request, principal()))
                    .isInstanceOf(LeagueArchivedException.class)
                    .hasMessage("League 10 is archived");
            verify(leagueRepository, never()).save(any());
        }

        @Test
        void archived_nonAdmin_throwsAccessDenied_notArchived() {
            stubLeague(LeagueStatus.ARCHIVED);
            doThrow(new AccessDeniedException("not a league admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            UpdateLeagueRequest request = new UpdateLeagueRequest(LEAGUE_ID, "Renamed", null, null, null, 3L);

            assertThatThrownBy(() -> service.updateLeague(request, principal()))
                    .isInstanceOf(AccessDeniedException.class);
            verify(leagueRepository, never()).save(any());
        }

        @Test
        void archived_withStaleVersionAndBadTimezone_throwsLeagueArchived() {
            stubLeague(LeagueStatus.ARCHIVED);
            UpdateLeagueRequest request = new UpdateLeagueRequest(LEAGUE_ID, null, null, null, "Mars/Olympus", 2L);

            assertThatThrownBy(() -> service.updateLeague(request, principal()))
                    .isInstanceOf(LeagueArchivedException.class)
                    .hasMessage("League 10 is archived");
            verify(leagueRepository, never()).save(any());
        }

        @Test
        void active_updatesProvidedFieldsOnly() {
            stubLeague(LeagueStatus.ACTIVE);
            UpdateLeagueRequest request = new UpdateLeagueRequest(LEAGUE_ID, "Renamed", null, null, null, 3L);

            League result = service.updateLeague(request, principal());

            assertThat(result.getName()).isEqualTo("Renamed");
            assertThat(result.getTimezone()).isEqualTo("America/New_York");
            assertThat(result.getVisibility()).isEqualTo(LeagueVisibility.UNLISTED);
            verify(leagueRepository).save(result);
        }
    }

    @Nested
    class ArchiveClosesTheBooks {

        private static final Long LEAGUE_ID = 10L;
        private static final List<Long> UPCOMING_IDS = List.of(3L, 4L);

        private League stubLeague(LeagueStatus status) {
            League league = league(LEAGUE_ID, LeagueVisibility.UNLISTED);
            league.setStatus(status);
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
            return league;
        }

        private void stubUpcomingIds() {
            when(gameResultRepository.findIdsToCancelAtArchive(eq(LEAGUE_ID), any()))
                    .thenReturn(UPCOMING_IDS);
        }

        @Test
        void archive_flushesOwnerBeforeRevokes_withOneInstant() {
            League league = stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();
            Instant before = Instant.now();

            ArchivedLeague result = service.archiveLeague(LEAGUE_ID, principal());

            assertThat(result.league().getStatus()).isEqualTo(LeagueStatus.ARCHIVED);
            ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
            InOrder order = inOrder(
                    leagueRepository,
                    invitationRepository,
                    inviteLinkRepository,
                    gameResultRepository,
                    gameLifecycleService);
            order.verify(leagueRepository).saveAndFlush(league);
            order.verify(invitationRepository)
                    .revokePendingForOwner(
                            eq(OwnerType.LEAGUE),
                            eq(LEAGUE_ID),
                            eq(InvitationStatus.SENT),
                            eq(InvitationStatus.REVOKED),
                            now.capture(),
                            eq(CREATOR_ID));
            order.verify(inviteLinkRepository)
                    .revokeActiveForOwner(eq(OwnerType.LEAGUE), eq(LEAGUE_ID), now.capture(), eq(CREATOR_ID));
            order.verify(gameResultRepository).findIdsToCancelAtArchive(eq(LEAGUE_ID), now.capture());
            order.verify(gameLifecycleService).cancelForOwnerArchive(eq(UPCOMING_IDS), now.capture(), eq(CREATOR_ID));
            assertThat(now.getAllValues()).hasSize(4).containsOnly(now.getValue());
            assertThat(now.getValue()).isAfterOrEqualTo(before);
            verify(leagueRepository, never()).save(any());
        }

        @Test
        void archive_cancelsTheUpcomingGames_andReportsTheirCount() {
            stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();
            // Core skips a game that changed after the id query, so the count is what core cancelled.
            when(gameLifecycleService.cancelForOwnerArchive(eq(UPCOMING_IDS), any(), eq(CREATOR_ID)))
                    .thenReturn(List.of(3L));

            ArchivedLeague result = service.archiveLeague(LEAGUE_ID, principal());

            assertThat(result.cancelledGameCount()).isEqualTo(1);
        }

        @Test
        void archive_publishesLeagueArchivedEventWithTheCancelledCount() {
            stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();
            when(gameLifecycleService.cancelForOwnerArchive(eq(UPCOMING_IDS), any(), eq(CREATOR_ID)))
                    .thenReturn(List.of(3L, 4L));

            service.archiveLeague(LEAGUE_ID, principal());

            verify(eventPublisher).publishEvent(new LeagueArchivedEvent(LEAGUE_ID, CREATOR_ID, 2));
        }

        /** LeagueServiceImpl has no GameRepository, so it cannot load a Game before core's locked load (F10). */
        @Test
        void archive_handsCoreExactlyTheIdsOfTheScalarQuery() {
            stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();

            service.archiveLeague(LEAGUE_ID, principal());

            ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
            verify(gameResultRepository).findIdsToCancelAtArchive(eq(LEAGUE_ID), now.capture());
            verify(gameLifecycleService).cancelForOwnerArchive(List.of(3L, 4L), now.getValue(), CREATOR_ID);
        }

        @Test
        void archive_alreadyArchived_cancelsNothing_countZero() {
            stubLeague(LeagueStatus.ARCHIVED);

            ArchivedLeague result = service.archiveLeague(LEAGUE_ID, principal());

            assertThat(result.league().getStatus()).isEqualTo(LeagueStatus.ARCHIVED);
            assertThat(result.cancelledGameCount()).isZero();
            verifyNoInteractions(
                    invitationRepository, inviteLinkRepository, gameResultRepository, gameLifecycleService);
            verify(leagueRepository, never()).saveAndFlush(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archive_deniedCaller_cancelsNothing() {
            stubLeague(LeagueStatus.ACTIVE);
            doThrow(new AccessDeniedException("not a league admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ARCHIVE));

            assertThatThrownBy(() -> service.archiveLeague(LEAGUE_ID, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verify(leagueRepository, never()).saveAndFlush(any());
            verifyNoInteractions(
                    invitationRepository,
                    inviteLinkRepository,
                    gameResultRepository,
                    gameLifecycleService,
                    eventPublisher);
        }

        @Test
        void archive_neverCallsTheGatedCancel() {
            stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();

            service.archiveLeague(LEAGUE_ID, principal());

            verify(gameLifecycleService, never()).cancelGame(any(), any(), any());
        }

        @Test
        void archive_completesActiveSeasonsAfterTheFlush_publishesNoSeasonEvent() {
            League league = stubLeague(LeagueStatus.ACTIVE);
            stubUpcomingIds();
            List<Season> active = List.of(activeSeason(1L), activeSeason(2L));
            when(seasonRepository.findByLeagueIdAndStatus(LEAGUE_ID, SeasonStatus.ACTIVE))
                    .thenReturn(active);

            service.archiveLeague(LEAGUE_ID, principal());

            InOrder order = inOrder(leagueRepository, gameLifecycleService, seasonRepository, eventPublisher);
            order.verify(leagueRepository).saveAndFlush(league);
            order.verify(gameLifecycleService).cancelForOwnerArchive(eq(UPCOMING_IDS), any(), eq(CREATOR_ID));
            order.verify(seasonRepository).findByLeagueIdAndStatus(LEAGUE_ID, SeasonStatus.ACTIVE);
            order.verify(seasonRepository).saveAll(active);
            order.verify(eventPublisher).publishEvent(any(LeagueArchivedEvent.class));
            assertThat(active).extracting(Season::getStatus).containsOnly(SeasonStatus.COMPLETED);
            ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
            verify(eventPublisher, atLeastOnce()).publishEvent(events.capture());
            assertThat(events.getAllValues()).noneMatch(SeasonStatusChangedEvent.class::isInstance);
        }

        @Test
        void archive_alreadyArchived_touchesNoSeason() {
            stubLeague(LeagueStatus.ARCHIVED);

            service.archiveLeague(LEAGUE_ID, principal());

            verifyNoInteractions(seasonRepository);
        }

        private Season activeSeason(Long id) {
            Season season = new Season();
            season.setId(id);
            season.setLeagueId(LEAGUE_ID);
            season.setStatus(SeasonStatus.ACTIVE);
            return season;
        }
    }

    @Nested
    class ResolveByIdOrSlug {

        @BeforeEach
        void stubResource() {
            stubRealLeagueResource();
        }

        @Test
        void allowed_returnsLeague_checkedAsReadOnTheLeagueResource() {
            League league = league(5L, LeagueVisibility.UNLISTED);
            when(leagueRepository.findById(5L)).thenReturn(Optional.of(league));
            when(leagueRepository.findByIdIn(Set.of(5L))).thenReturn(List.of(league));
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(allow(Set.of(5L)));

            assertThat(service.resolveByIdOrSlug("5", principal())).contains(league);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext).isAllowedMany(argThat(p -> p.id().equals(CREATOR_ID)), captor.capture());
            assertThat(captor.getValue()).hasSize(1);
            PermissionActionsOnResource request = captor.getValue().getFirst();
            assertThat(request.getResource().getKind()).isEqualTo("league");
            assertThat(request.getResource()
                            .getAttributes()
                            .get("leagueVisibility")
                            .getAttributeValue()
                            .toValue()
                            .getStringValue())
                    .isEqualTo("UNLISTED");
            assertThat(request.getResourceActions()).containsExactly(PlaygroundResourceAction.READ);
        }

        @Test
        void denied_isEmpty() {
            League league = league(5L, LeagueVisibility.UNLISTED);
            when(leagueRepository.findById(5L)).thenReturn(Optional.of(league));
            when(leagueRepository.findByIdIn(Set.of(5L))).thenReturn(List.of(league));
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(allow(Set.of()));

            assertThat(service.resolveByIdOrSlug("5", principal())).isEmpty();
        }

        @Test
        void orgSlashLeagueSlug_resolvesThenChecks() {
            Organization org = new Organization();
            org.setId(ORG_ID);
            League league = league(5L, LeagueVisibility.PUBLIC);
            when(organizationRepository.findBySlug("metro")).thenReturn(Optional.of(org));
            when(leagueRepository.findByOrganizationIdAndSlug(ORG_ID, "hoops")).thenReturn(Optional.of(league));
            when(leagueRepository.findByIdIn(Set.of(5L))).thenReturn(List.of(league));
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(allow(Set.of(5L)));

            assertThat(service.resolveByIdOrSlug("metro/hoops", principal())).contains(league);
        }

        @Test
        void notFound_isEmpty_withoutACerbosCall() {
            when(leagueRepository.findById(5L)).thenReturn(Optional.empty());

            assertThat(service.resolveByIdOrSlug("5", principal())).isEmpty();
            verify(permissionContext, never()).isAllowedMany(any(), anyList());
        }
    }

    @Nested
    class FindReadableByIds {

        @Test
        void keepsOnlyLeaguesCerbosAllows() {
            stubRealLeagueResource();
            League visible = league(1L, LeagueVisibility.PUBLIC);
            League hidden = league(2L, LeagueVisibility.UNLISTED);
            when(leagueRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(visible, hidden));
            when(leagueRepository.findByIdIn(Set.of(1L, 2L))).thenReturn(List.of(visible, hidden));
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.findReadableByIds(List.of(1L, 2L), principal())).containsExactly(visible);
        }

        @Test
        void noIds_noLookups() {
            assertThat(service.findReadableByIds(List.of(), principal())).isEmpty();
            verify(leagueRepository, never()).findByIdIn(anyCollection());
            verify(permissionContext, never()).isAllowedMany(any(), anyList());
        }

        @Test
        void usesSameMemo() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            League visible = league(1L, LeagueVisibility.PUBLIC);
            League hidden = league(2L, LeagueVisibility.UNLISTED);
            when(leagueRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(visible, hidden));
            when(leagueRepository.findByIdIn(Set.of(1L, 2L))).thenReturn(List.of(visible, hidden));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            service.findReadableByIds(List.of(1L, 2L), principal);

            assertThat(service.readableLeagueIds(Set.of(1L, 2L), principal)).containsExactly(1L);
            verify(permissionContext, times(1)).isAllowedMany(eq(principal), anyList());
        }
    }

    /** Answers {@code isAllowedMany} with {@code true} iff the resource id is in {@code allowedIds}. */
    private static Answer<Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>>> allow(Set<Long> allowedIds) {
        return inv -> {
            List<PermissionActionsOnResource> requested = inv.getArgument(1);
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
            for (PermissionActionsOnResource actionsOnResource : requested) {
                boolean allowed = allowedIds.contains(
                        Long.parseLong(actionsOnResource.getResource().getId()));
                Map<PlaygroundResourceAction, Boolean> byAction = new HashMap<>();
                for (PlaygroundResourceAction action : actionsOnResource.getResourceActions()) {
                    byAction.put(action, allowed);
                }
                result.put(actionsOnResource.getResource(), byAction);
            }
            return result;
        };
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<PermissionActionsOnResource>> requestCaptor() {
        return ArgumentCaptor.forClass((Class<List<PermissionActionsOnResource>>) (Class<?>) List.class);
    }

    private void stubRealLeagueResource() {
        when(permissionContext.leagueResource(any(League.class))).thenCallRealMethod();
        when(permissionContext.leagueResource(anyLong(), anyLong(), any(LeagueVisibility.class)))
                .thenCallRealMethod();
    }

    @Nested
    class ReadableLeagueIds {

        @Test
        void oneBatchedCallForAllLeagues() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L, 2L)))
                    .thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC), league(2L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.readableLeagueIds(Set.of(1L, 2L), principal)).containsExactly(1L);
            verify(permissionContext, times(1)).isAllowedMany(eq(principal), anyList());
        }

        @Test
        void emptyInput_noQueryNoCerbos() {
            assertThat(service.readableLeagueIds(Set.of(), principal())).isEmpty();

            verifyNoInteractions(leagueRepository, permissionContext);
        }

        @Test
        void mapsResultsByLeagueId_notPosition() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L, 2L, 3L)))
                    .thenReturn(List.of(
                            league(3L, LeagueVisibility.PUBLIC),
                            league(1L, LeagueVisibility.PUBLIC),
                            league(2L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(2L)));

            assertThat(service.readableLeagueIds(Set.of(1L, 2L, 3L), principal)).containsExactly(2L);
        }

        @Test
        void unknownId_excludedWithoutResource() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L, 99L))).thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L, 99L)));

            Set<Long> readable = service.readableLeagueIds(Set.of(1L, 99L), principal);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext).isAllowedMany(eq(principal), captor.capture());
            assertThat(captor.getValue()).hasSize(1);
            assertThat(captor.getValue().getFirst().getResource().getId()).isEqualTo("1");
            assertThat(readable).containsExactly(1L);
        }

        @Test
        void nullPrincipal_checksAsAnonymous() {
            stubRealLeagueResource();
            when(leagueRepository.findByIdIn(Set.of(1L))).thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.readableLeagueIds(Set.of(1L), null)).containsExactly(1L);

            ArgumentCaptor<PlaygroundPrincipal> principalCaptor = ArgumentCaptor.forClass(PlaygroundPrincipal.class);
            verify(permissionContext).isAllowedMany(principalCaptor.capture(), anyList());
            assertThat(principalCaptor.getValue().id()).isEqualTo(SecurityConstants.ANONYMOUS_USER_ID);
        }

        @Test
        void secondCallSamePrincipal_noCerbosCall() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L, 2L)))
                    .thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC), league(2L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.readableLeagueIds(Set.of(1L, 2L), principal)).containsExactly(1L);
            assertThat(service.readableLeagueIds(Set.of(1L, 2L), principal)).containsExactly(1L);

            verify(permissionContext, times(1)).isAllowedMany(eq(principal), anyList());
        }

        @Test
        void overlappingCall_asksOnlyForMisses() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L, 2L)))
                    .thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC), league(2L, LeagueVisibility.PUBLIC)));
            when(leagueRepository.findByIdIn(Set.of(3L))).thenReturn(List.of(league(3L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L, 3L)));

            service.readableLeagueIds(Set.of(1L, 2L), principal);
            Set<Long> readable = service.readableLeagueIds(Set.of(1L, 3L), principal);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext, times(2)).isAllowedMany(eq(principal), captor.capture());
            List<PermissionActionsOnResource> secondRequest =
                    captor.getAllValues().get(1);
            assertThat(secondRequest).hasSize(1);
            assertThat(secondRequest.getFirst().getResource().getId()).isEqualTo("3");
            assertThat(readable).containsExactlyInAnyOrder(1L, 3L);
        }

        @Test
        void clearedAttributes_reasks() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L))).thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            service.readableLeagueIds(Set.of(1L), principal);
            principal.attributes().clear();
            service.readableLeagueIds(Set.of(1L), principal);

            verify(permissionContext, times(2)).isAllowedMany(eq(principal), anyList());
        }
    }

    @Nested
    class AdministrableLeagueIds {

        @Test
        void anonymous_emptyWithoutCall() {
            assertThat(service.administrableLeagueIds(Set.of(1L), null)).isEmpty();
            assertThat(service.administrableLeagueIds(Set.of(1L), SecurityUtil.getAnonymousUser()))
                    .isEmpty();

            verifyNoInteractions(permissionContext);
        }

        @Test
        void checksUpdateAction() {
            stubRealLeagueResource();
            PlaygroundPrincipal principal = principal();
            when(leagueRepository.findByIdIn(Set.of(1L))).thenReturn(List.of(league(1L, LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.administrableLeagueIds(Set.of(1L), principal)).containsExactly(1L);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext).isAllowedMany(eq(principal), captor.capture());
            assertThat(captor.getValue().getFirst().getResourceActions())
                    .isEqualTo(Set.of(PlaygroundResourceAction.UPDATE));
        }
    }

    @Nested
    class ArchivePreviews {

        private PlaygroundPrincipal principal;

        @BeforeEach
        void stubResource() {
            stubRealLeagueResource();
            principal = principal();
        }

        @Test
        void admin_activeLeague_returnsTheCounts() {
            stubLeagues(leagueWithStatus(1L, LeagueStatus.ACTIVE));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));
            when(gameResultRepository.countArchivePreview(eq(Set.of(1L)), any()))
                    .thenReturn(List.of(countsRow(1L, 1, 2, 3)));
            when(seasonRepository.findByLeagueIdInAndStatus(Set.of(1L), SeasonStatus.ACTIVE))
                    .thenReturn(List.of(activeSeasonOf(1L)));

            assertThat(service.archivePreviews(Set.of(1L), principal))
                    .isEqualTo(Map.of(1L, new LeagueArchivePreview(1, 2, 3, 1)));
        }

        @Test
        void leagueWithNoGames_returnsZeros() {
            stubLeagues(leagueWithStatus(1L, LeagueStatus.ACTIVE));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            assertThat(service.archivePreviews(Set.of(1L), principal))
                    .isEqualTo(Map.of(1L, new LeagueArchivePreview(0, 0, 0, 0)));
        }

        /** The empty-set guard: a native {@code in ()} is not valid SQL. */
        @Test
        void notAllowedToArchive_returnsNothing_countsNeverQueried() {
            stubLeagues(leagueWithStatus(1L, LeagueStatus.ACTIVE));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of()));

            assertThat(service.archivePreviews(Set.of(1L), principal)).isEmpty();

            verifyNoInteractions(gameResultRepository, seasonRepository);
        }

        @Test
        void archivedLeague_returnsNothing_noCerbosRequestForIt() {
            stubLeagues(leagueWithStatus(1L, LeagueStatus.ACTIVE), leagueWithStatus(2L, LeagueStatus.ARCHIVED));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L, 2L)));

            assertThat(service.archivePreviews(Set.of(1L, 2L), principal)).containsOnlyKeys(1L);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext).isAllowedMany(eq(principal), captor.capture());
            assertThat(captor.getValue())
                    .extracting(request -> request.getResource().getId())
                    .containsExactly("1");
        }

        @Test
        void anonymous_returnsNothing_noCerbos() {
            assertThat(service.archivePreviews(Set.of(1L), null)).isEmpty();
            assertThat(service.archivePreviews(Set.of(1L), SecurityUtil.getAnonymousUser()))
                    .isEmpty();

            verifyNoInteractions(leagueRepository, permissionContext, gameResultRepository, seasonRepository);
        }

        @Test
        void batch_oneCerbosCallOneCountQueryOneSeasonQuery() {
            Set<Long> ids = Set.of(1L, 2L, 3L);
            stubLeagues(
                    leagueWithStatus(1L, LeagueStatus.ACTIVE),
                    leagueWithStatus(2L, LeagueStatus.ACTIVE),
                    leagueWithStatus(3L, LeagueStatus.ACTIVE));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(ids));
            when(gameResultRepository.countArchivePreview(eq(ids), any()))
                    .thenReturn(List.of(countsRow(1L, 1, 0, 0), countsRow(3L, 0, 0, 2)));
            when(seasonRepository.findByLeagueIdInAndStatus(ids, SeasonStatus.ACTIVE))
                    .thenReturn(List.of(activeSeasonOf(2L), activeSeasonOf(2L)));

            assertThat(service.archivePreviews(ids, principal))
                    .isEqualTo(Map.of(
                            1L, new LeagueArchivePreview(1, 0, 0, 0),
                            2L, new LeagueArchivePreview(0, 0, 0, 2),
                            3L, new LeagueArchivePreview(0, 0, 2, 0)));
            verify(leagueRepository, times(1)).findByIdIn(ids);
            verify(permissionContext, times(1)).isAllowedMany(eq(principal), anyList());
            verify(gameResultRepository, times(1)).countArchivePreview(eq(ids), any());
            verify(seasonRepository, times(1)).findByLeagueIdInAndStatus(ids, SeasonStatus.ACTIVE);
        }

        @Test
        void checksTheArchiveAction() {
            stubLeagues(leagueWithStatus(1L, LeagueStatus.ACTIVE), leagueWithStatus(2L, LeagueStatus.ACTIVE));
            when(permissionContext.isAllowedMany(eq(principal), anyList())).thenAnswer(allow(Set.of(1L)));

            service.archivePreviews(Set.of(1L, 2L), principal);

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = requestCaptor();
            verify(permissionContext).isAllowedMany(eq(principal), captor.capture());
            assertThat(captor.getValue())
                    .hasSize(2)
                    .allSatisfy(request -> assertThat(request.getResourceActions())
                            .isEqualTo(Set.of(PlaygroundResourceAction.ARCHIVE)));
        }

        private void stubLeagues(League... leagues) {
            Set<Long> ids = new HashSet<>();
            for (League league : leagues) {
                ids.add(league.getId());
            }
            when(leagueRepository.findByIdIn(ids)).thenReturn(List.of(leagues));
        }

        private League leagueWithStatus(Long id, LeagueStatus status) {
            League league = league(id, LeagueVisibility.UNLISTED);
            league.setStatus(status);
            return league;
        }

        private Season activeSeasonOf(Long leagueId) {
            Season season = new Season();
            season.setLeagueId(leagueId);
            season.setStatus(SeasonStatus.ACTIVE);
            return season;
        }

        private ArchivePreviewCountsRow countsRow(
                Long leagueId, long gamesToCancel, long unconfirmedResults, long unreportedPastGames) {
            return new ArchivePreviewCountsRow() {
                @Override
                public Long getLeagueId() {
                    return leagueId;
                }

                @Override
                public long getGamesToCancel() {
                    return gamesToCancel;
                }

                @Override
                public long getUnconfirmedResults() {
                    return unconfirmedResults;
                }

                @Override
                public long getUnreportedPastGames() {
                    return unreportedPastGames;
                }
            };
        }
    }
}
