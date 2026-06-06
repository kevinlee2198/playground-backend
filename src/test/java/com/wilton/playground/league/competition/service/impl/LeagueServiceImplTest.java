package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.LeagueGameDefaultsRequiredException;
import com.wilton.playground.league.exception.LeagueGameDefaultsSportMismatchException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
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
    private SlugGenerationService slugGenerationService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ChatRoomService chatRoomService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private LeagueServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueServiceImpl(
                leagueRepository,
                organizationRepository,
                membershipRepository,
                slugGenerationService,
                permissionContext,
                chatRoomService,
                eventPublisher);
        when(leagueRepository.save(any(League.class))).thenAnswer(inv -> {
            League league = inv.getArgument(0);
            if (league.getId() == null) {
                league.setId(99L);
            }
            return league;
        });
        when(membershipRepository.save(any(LeagueMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slugGenerationService.generateSlug(any(), any(), any())).thenReturn("my-league");
        when(organizationRepository.existsById(ORG_ID)).thenReturn(true);
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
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
                    null,
                    new LeagueGameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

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
            when(organizationRepository.existsById(ORG_ID)).thenReturn(false);
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "America/New_York",
                    null,
                    null);

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(OrganizationNotFoundException.class);

            verify(leagueRepository, never()).save(any());
            verify(chatRoomService, never()).createLeagueChatRoom(anyLong(), anyLong());
        }

        @Test
        void invalidTimezone_throwsInvalidTimezone() {
            CreateLeagueRequest request = new CreateLeagueRequest(
                    ORG_ID,
                    "My League",
                    SportType.BASKETBALL,
                    null,
                    null,
                    LeagueVisibility.PUBLIC,
                    "Not/A/Zone",
                    null,
                    null);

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
                    null,
                    new LeagueGameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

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
                    null,
                    null);

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(LeagueGameDefaultsRequiredException.class)
                    .satisfies(thrown -> assertThat(((LeagueGameDefaultsRequiredException) thrown).getSportType())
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
                    null,
                    new LeagueGameDefaults.Tennis(TennisFormat.SINGLES, 3, true));

            assertThatThrownBy(() -> service.createLeague(request, principal()))
                    .isInstanceOf(LeagueGameDefaultsSportMismatchException.class)
                    .satisfies(thrown -> {
                        LeagueGameDefaultsSportMismatchException ex = (LeagueGameDefaultsSportMismatchException) thrown;
                        assertThat(ex.getExpectedSport()).isEqualTo(SportType.BASKETBALL);
                        assertThat(ex.getProvidedSport()).isEqualTo(SportType.TENNIS);
                    });

            verify(leagueRepository, never()).save(any());
        }
    }
}
