package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.exception.HiddenUserNotFoundException;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.ParticipantAuthRow;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameScoreEditHook;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class GameParticipantServiceImplTest {

    private GameParticipantService service;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private ParticipantMetadataService participantMetadataService;

    @Mock
    private GameMediaService gameMediaService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private GuestParticipantRepository guestParticipantRepository;

    @Mock
    private GameOutcomeService gameOutcomeService;

    @Mock
    private GameScoreEditHook gameScoreEditHook;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameService gameService;

    @Mock
    private RecordedGamePlayers recordedGamePlayers;

    @Mock
    private HiddenUsers hiddenUsers;

    @Mock
    private SelfJoinAcrossABlock selfJoinAcrossABlock;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        when(individualParticipantRepository.findGameIdsByIdIn(anyCollection())).thenReturn(Set.of(1L));
        when(teamInstanceRepository.findGameIdById(any())).thenReturn(Optional.of(1L));
        when(teamInstanceRepository.findGameIdsByIdIn(anyCollection())).thenReturn(Set.of(1L));
        when(teamInstanceRepository.findRosterRowsByIdIn(anyCollection()))
                .thenAnswer(inv -> emptyTeamRows(1L, inv.getArgument(0)));
        when(individualParticipantRepository.findAuthRowsByIdIn(anyCollection()))
                .thenAnswer(inv -> participantRows(1L, 10L, inv.getArgument(0)));
        when(gameRepository.findAuthRowsByIdIn(anyCollection())).thenAnswer(inv -> authRows(inv.getArgument(0)));
        service = new GameParticipantServiceImpl(
                teamInstanceRepository,
                individualParticipantRepository,
                gameRepository,
                playgroundUserRepository,
                permissionService,
                gameMetadataService,
                participantMetadataService,
                gameMediaService,
                gameOwnershipResolver,
                gameEventPublisher,
                gameInviteeResolver,
                guestParticipantRepository,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameOutcomeService,
                List.of(gameScoreEditHook),
                gameWriteGate,
                gameService,
                recordedGamePlayers,
                hiddenUsers,
                selfJoinAcrossABlock);
        TransactionSynchronizationManager.initSynchronization();
        when(gameInviteeResolver.resolve(any())).thenReturn(new GameInviteeResolver.GameInvitees(List.of(), List.of()));
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Nested
    class AreUsersInGame {

        @Test
        void teamSport_returnsUsersFoundInTeamTable() {
            when(teamInstanceRepository.findUserIdsInGame(1L, Set.of(10L, 11L))).thenReturn(Set.of(10L));
            when(individualParticipantRepository.findUserIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of());

            Map<Long, Boolean> result = service.areUsersInGame(Set.of(10L, 11L), 1L, TestConstants.principal(1L));

            assertTrue(result.get(10L));
            org.junit.jupiter.api.Assertions.assertFalse(result.get(11L));
        }

        @Test
        void individualSport_returnsUsersFoundInIndividualTable() {
            when(teamInstanceRepository.findUserIdsInGame(1L, Set.of(10L, 11L))).thenReturn(Set.of());
            when(individualParticipantRepository.findUserIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of(11L));

            Map<Long, Boolean> result = service.areUsersInGame(Set.of(10L, 11L), 1L, TestConstants.principal(1L));

            org.junit.jupiter.api.Assertions.assertFalse(result.get(10L));
            assertTrue(result.get(11L));
        }

        @Test
        void unionsResultsFromBothTables() {
            when(teamInstanceRepository.findUserIdsInGame(1L, Set.of(10L, 11L, 12L)))
                    .thenReturn(Set.of(10L));
            when(individualParticipantRepository.findUserIdsInGame(1L, Set.of(10L, 11L, 12L)))
                    .thenReturn(Set.of(11L));

            Map<Long, Boolean> result = service.areUsersInGame(Set.of(10L, 11L, 12L), 1L, TestConstants.principal(1L));

            assertTrue(result.get(10L));
            assertTrue(result.get(11L));
            org.junit.jupiter.api.Assertions.assertFalse(result.get(12L));
        }
    }

    @Nested
    class CreateIndividualParticipant {

        @Test
        void createsParticipant() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playgroundUserRepository.existsById(10L)).thenReturn(true);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> {
                        IndividualParticipant ip = inv.getArgument(0);
                        ip.setId(100L);
                        return ip;
                    });

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setUserId(10L);

            IndividualParticipant result = service.createIndividualParticipant(request, TestConstants.principal(1L));

            assertNotNull(result);
            assertEquals(game, result.getGame());
            verify(participantMetadataService).createIndividualMetadata(result);
        }

        @Test
        void authorizationCheck_passesIndividualParticipantEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playgroundUserRepository.existsById(10L)).thenReturn(true);
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> {
                        IndividualParticipant ip = inv.getArgument(0);
                        ip.setId(100L);
                        return ip;
                    });

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setUserId(10L);

            service.createIndividualParticipant(request, TestConstants.principal(1L));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
            assertTrue(attrs.containsKey("participant_user_id"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playgroundUserRepository.existsById(10L)).thenReturn(true);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setUserId(10L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(999L);
            request.setUserId(10L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.createIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void userNotFound_throwsResourceNotFound() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playgroundUserRepository.existsById(999L)).thenReturn(false);

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setUserId(999L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.createIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void teamSport_throwsIllegalArgument() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setUserId(10L);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void createIndividualParticipant_locksTheParentBeforeTheGameLoad() {
            Game game = createGame(1L, 1L);
            stubIndividualGame(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            service.createIndividualParticipant(individualRequest(1L, 10L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findById(1L);
        }

        @Test
        void createIndividualParticipant_readOnly_throws_nothingSaved() {
            Game game = leagueGame(1L, 7L);
            stubIndividualGame(game, parentLock(Set.of(1L), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertReadOnly(
                    () -> service.createIndividualParticipant(individualRequest(1L, 10L), TestConstants.principal(1L)),
                    1L);
            verify(individualParticipantRepository, never()).save(any());
            verify(participantMetadataService, never()).createIndividualMetadata(any());
        }

        @Test
        void createIndividualParticipant_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            stubIndividualGame(game, parentLock(Set.of(1L), game));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createIndividualParticipant(individualRequest(1L, 10L), TestConstants.principal(3L)));
            verify(individualParticipantRepository, never()).save(any());
        }

        @Test
        void createIndividualParticipant_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubIndividualGame(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.createIndividualParticipant(
                            individualRequest(1L, 10L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(individualParticipantRepository, never()).save(any());
        }

        private void stubIndividualGame(Game game, GameParentLock parentLock) {
            when(gameWriteGate.lockParentsOf(List.of(game.getId()))).thenReturn(parentLock);
            when(gameRepository.findById(game.getId())).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playgroundUserRepository.existsById(10L)).thenReturn(true);
            stubOwnershipResolve(game.getId(), 1L);
        }

        private CreateIndividualParticipantRequest individualRequest(Long gameId, Long userId) {
            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(gameId);
            request.setUserId(userId);
            return request;
        }
    }

    @Nested
    class CreateGuestParticipant {

        private Game singlesTennisGame() {
            Game game = createGame(1L, 1L);
            game.setSportType(SportType.TENNIS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata metadata = new TennisGameMetadata();
            metadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(metadata);
            stubOwnershipResolve(1L, 1L);
            return game;
        }

        @Test
        void savesGuestAndGuestBackedIndividualParticipant() {
            Game game = singlesTennisGame();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> {
                GuestParticipant g = inv.getArgument(0);
                g.setId(500L);
                return g;
            });
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            IndividualParticipant result =
                    service.createGuestParticipant(1L, "Dave", 1L, GuestSource.RSVP, TestConstants.principal(1L));

            ArgumentCaptor<GuestParticipant> guest = ArgumentCaptor.forClass(GuestParticipant.class);
            verify(guestParticipantRepository).save(guest.capture());
            assertEquals("Dave", guest.getValue().getDisplayName());
            assertEquals(1L, guest.getValue().getAddedByUserId());
            assertEquals(game, result.getGame());
            assertEquals(500L, result.getGuestParticipantId());
            assertEquals(null, result.getUserId());
            verify(participantMetadataService).createIndividualMetadata(result);
        }

        @Test
        void explicitAttribution_setsAddedByUserId_notTheCaller() {
            singlesTennisGame();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            service.createGuestParticipant(1L, "Dave", 77L, GuestSource.RSVP, TestConstants.principal(1L));

            ArgumentCaptor<GuestParticipant> guest = ArgumentCaptor.forClass(GuestParticipant.class);
            verify(guestParticipantRepository).save(guest.capture());
            assertEquals(77L, guest.getValue().getAddedByUserId());
        }

        @Test
        void createGuestParticipant_storesTheGivenSource_rsvp() {
            singlesTennisGame();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            service.createGuestParticipant(1L, "Dave", 77L, GuestSource.RSVP, TestConstants.principal(1L));

            ArgumentCaptor<GuestParticipant> guest = ArgumentCaptor.forClass(GuestParticipant.class);
            verify(guestParticipantRepository).save(guest.capture());
            assertThat(guest.getValue().getSource()).isEqualTo(GuestSource.RSVP);
        }

        @Test
        void authorizesAsGameUpdate_managerOnly() {
            singlesTennisGame();
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            service.createGuestParticipant(1L, "Dave", 1L, GuestSource.RSVP, TestConstants.principal(1L));

            assertEquals("game", captor.getValue().getResource().getKind());
            assertEquals(
                    Set.of(PlaygroundResourceAction.UPDATE), captor.getValue().getResourceActions());
        }

        @Test
        void denied_throwsAndSavesNothing() {
            singlesTennisGame();
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createGuestParticipant(
                            1L, "Dave", 2L, GuestSource.RSVP, TestConstants.principal(2L)));
            verify(guestParticipantRepository, never()).save(any());
            verify(individualParticipantRepository, never()).save(any());
        }

        @Test
        void teamParticipationGame_throwsIllegalArgument() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata metadata = new BasketballGameMetadata();
            metadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(metadata);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createGuestParticipant(
                            1L, "Dave", 1L, GuestSource.RSVP, TestConstants.principal(1L)));
            verify(guestParticipantRepository, never()).save(any());
        }

        @Test
        void blankDisplayName_throwsIllegalArgument() {
            singlesTennisGame();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createGuestParticipant(1L, "  ", 1L, GuestSource.RSVP, TestConstants.principal(1L)));
            verify(guestParticipantRepository, never()).save(any());
        }

        @Test
        void unknownGame_throwsResourceNotFound() {
            when(gameRepository.findById(1L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.createGuestParticipant(
                            1L, "Dave", 1L, GuestSource.RSVP, TestConstants.principal(1L)));
        }

        @Test
        void createGuestParticipant_neverCallsTheGate() {
            singlesTennisGame();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> inv.getArgument(0));

            service.createGuestParticipant(1L, "Dave", 77L, GuestSource.RSVP, TestConstants.principal(1L));

            verifyNoInteractions(gameWriteGate);
        }
    }

    @Nested
    class AddGuestToTeamInstance {

        private TeamInstance lockedTeam() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            ti.setGuests(new HashSet<>());
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            return ti;
        }

        @Test
        void addsGuestToTeamGuests() {
            TeamInstance ti = lockedTeam();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));

            service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L));

            assertEquals(1, ti.getGuests().size());
            GuestParticipant guest = ti.getGuests().iterator().next();
            assertEquals("Dave", guest.getDisplayName());
            assertEquals(1L, guest.getAddedByUserId());
            verify(teamInstanceRepository).save(ti);
        }

        @Test
        void addGuestToTeamInstance_storesOrganizerSource() {
            TeamInstance ti = lockedTeam();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));

            service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L));

            assertThat(ti.getGuests()).extracting(GuestParticipant::getSource).containsExactly(GuestSource.ORGANIZER);
        }

        @Test
        void authorizesAsGameUpdate_notSelfJoinAddUser() {
            lockedTeam();
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));

            service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L));

            assertEquals("game", captor.getAllValues().getFirst().getResource().getKind());
            assertEquals(
                    Set.of(PlaygroundResourceAction.UPDATE),
                    captor.getAllValues().getFirst().getResourceActions());
        }

        @Test
        void denied_throwsAndSavesNothing() {
            lockedTeam();
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(2L)));
            verify(guestParticipantRepository, never()).save(any());
        }

        @Test
        void unknownTeamInstance_throwsResourceNotFound() {
            when(teamInstanceRepository.findGameIdById(10L)).thenReturn(Optional.empty());

            ResourceNotFoundException e = assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L)));
            assertEquals("team-instance", e.getResourceName());
            verifyNoInteractions(gameWriteGate);
            verify(teamInstanceRepository, never()).findWithLockById(any());
        }

        @Test
        void blankDisplayName_throwsIllegalArgument() {
            lockedTeam();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.addGuestToTeamInstance(10L, "", TestConstants.principal(1L)));
        }

        @Test
        void addGuestToTeamInstance_leagueGame_locksTheParentThenTheGameThenTheTeam() {
            Game game = leagueGame(1L, 7L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(guestParticipantRepository.save(any(GuestParticipant.class))).thenAnswer(inv -> inv.getArgument(0));

            service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate, gameRepository);
            order.verify(teamInstanceRepository).findGameIdById(10L);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
        }

        @Test
        void addGuestToTeamInstance_readOnly_throws_noGuestSaved() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L)), 1L);
            verify(guestParticipantRepository, never()).save(any());
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void addGuestToTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(3L)));
            verify(guestParticipantRepository, never()).save(any());
        }

        @Test
        void addGuestToTeamInstance_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubLockedTeamInstance(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(() -> service.addGuestToTeamInstance(10L, "Dave", TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedCheck();
            verify(guestParticipantRepository, never()).save(any());
        }
    }

    @Nested
    class CreateTeamInstance {

        @Test
        void createsTeam() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> {
                TeamInstance ti = inv.getArgument(0);
                ti.setId(100L);
                return ti;
            });

            CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
            request.setGameId(1L);
            request.setName("Team A");

            TeamInstance result = service.createTeamInstance(request, TestConstants.principal(1L));

            assertNotNull(result);
            assertEquals("Team A", result.getName());
            verify(participantMetadataService).createTeamMetadata(result);
        }

        @Test
        void authorizationCheck_passesTeamInstanceEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> {
                TeamInstance ti = inv.getArgument(0);
                ti.setId(100L);
                return ti;
            });

            CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
            request.setGameId(1L);
            request.setName("Team A");

            service.createTeamInstance(request, TestConstants.principal(1L));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
        }

        @Test
        void authorizationCheck_carriesNoTarget() {
            Game game = createGame(1L, 1L);
            stubTeamGame(game, parentLock(Set.of(), game));
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));

            service.createTeamInstance(teamRequest(1L, "Team A"), TestConstants.principal(1L));

            assertThat(captor.getValue().getResourceActions()).containsExactly(PlaygroundResourceAction.CREATE);
            assertThat(captor.getValue().getResource().getAttributes()).doesNotContainKey("target_user_id");
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
            request.setGameId(1L);
            request.setName("Team A");

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createTeamInstance(request, TestConstants.principal(1L)));
        }

        @Test
        void createTeamInstance_locksTheParentBeforeTheGameLoad() {
            Game game = createGame(1L, 1L);
            stubTeamGame(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));

            service.createTeamInstance(teamRequest(1L, "Team A"), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findById(1L);
        }

        @Test
        void createTeamInstance_readOnly_throws_nothingSaved() {
            Game game = leagueGame(1L, 7L);
            stubTeamGame(game, parentLock(Set.of(1L), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertReadOnly(
                    () -> service.createTeamInstance(teamRequest(1L, "Team A"), TestConstants.principal(1L)), 1L);
            verify(teamInstanceRepository, never()).save(any());
            verify(participantMetadataService, never()).createTeamMetadata(any());
        }

        @Test
        void createTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            stubTeamGame(game, parentLock(Set.of(1L), game));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createTeamInstance(teamRequest(1L, "Team A"), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void createTeamInstance_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubTeamGame(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.createTeamInstance(teamRequest(1L, "Team A"), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(teamInstanceRepository, never()).save(any());
        }
    }

    @Nested
    class CreateTeamInstances {

        @Test
        void emptyList_returnsEmpty() {
            List<TeamInstance> result = service.createTeamInstances(List.of(), TestConstants.principal(1L));

            assertTrue(result.isEmpty());
        }

        @Test
        void createsAll() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            CreateTeamInstanceRequest req1 = new CreateTeamInstanceRequest();
            req1.setGameId(1L);
            req1.setName("Team A");
            CreateTeamInstanceRequest req2 = new CreateTeamInstanceRequest();
            req2.setGameId(1L);
            req2.setName("Team B");

            when(teamInstanceRepository.saveAll(anyList())).thenAnswer(inv -> {
                List<TeamInstance> list = inv.getArgument(0);
                for (int i = 0; i < list.size(); i++) {
                    list.get(i).setId((long) (i + 100));
                }
                return list;
            });

            List<TeamInstance> result = service.createTeamInstances(List.of(req1, req2), TestConstants.principal(1L));

            assertEquals(2, result.size());
        }

        @Test
        void mixedGames_throwsIllegalArgument() {
            CreateTeamInstanceRequest req1 = new CreateTeamInstanceRequest();
            req1.setGameId(1L);
            req1.setName("Team A");
            CreateTeamInstanceRequest req2 = new CreateTeamInstanceRequest();
            req2.setGameId(2L);
            req2.setName("Team B");

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createTeamInstances(List.of(req1, req2), TestConstants.principal(1L)));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateTeamInstanceRequest req = new CreateTeamInstanceRequest();
            req.setGameId(1L);
            req.setName("Team A");

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createTeamInstances(List.of(req), TestConstants.principal(1L)));
        }

        @Test
        void createTeamInstances_emptyInput_takesNoLock() {
            assertThat(service.createTeamInstances(List.of(), TestConstants.principal(1L)))
                    .isEmpty();
            verifyNoInteractions(gameWriteGate, gameRepository);
        }

        @Test
        void createTeamInstances_mixedGames_inputCheckFirst_noGateCall() {
            assertThatThrownBy(() -> service.createTeamInstances(
                            List.of(teamRequest(1L, "Team A"), teamRequest(2L, "Team B")), TestConstants.principal(1L)))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(gameWriteGate, gameRepository);
        }

        @Test
        void createTeamInstances_locksTheParentBeforeTheGameLoad() {
            Game game = createGame(1L, 1L);
            stubTeamGame(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(teamInstanceRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

            service.createTeamInstances(
                    List.of(teamRequest(1L, "Team A"), teamRequest(1L, "Team B")), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findById(1L);
        }

        @Test
        void createTeamInstances_readOnly_throws_nothingSaved() {
            Game game = leagueGame(1L, 7L);
            stubTeamGame(game, parentLock(Set.of(1L), game));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertReadOnly(
                    () -> service.createTeamInstances(
                            List.of(teamRequest(1L, "Team A"), teamRequest(1L, "Team B")), TestConstants.principal(1L)),
                    1L);
            verify(teamInstanceRepository, never()).saveAll(any());
            verify(participantMetadataService, never()).createTeamMetadata(any());
        }

        @Test
        void createTeamInstances_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            stubTeamGame(game, parentLock(Set.of(1L), game));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createTeamInstances(List.of(teamRequest(1L, "Team A")), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void createTeamInstances_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubTeamGame(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.createTeamInstances(
                            List.of(teamRequest(1L, "Team A")), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(teamInstanceRepository, never()).saveAll(any());
        }
    }

    @Nested
    class UpdateTeamInstanceScoreEditHook {

        private static final Long ACTOR_ID = 7L;
        private static final Map<Long, Integer> SCORES_BEFORE = Map.of(10L, 3, 11L, 1);
        private static final Map<Long, Integer> SCORES_AFTER = Map.of(10L, 0, 11L, 1);

        private Game game(GameStatus status, Long leagueId) {
            Game game = createGame(1L, 1L);
            game.setGameStatus(status);
            game.setLeagueId(leagueId);
            return game;
        }

        private UpdateTeamInstanceRequest scoreRequest(Long id, boolean withMetadata) {
            UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
            request.setId(id);
            request.setName(ArgumentValue.omitted());
            request.setDescription(ArgumentValue.omitted());
            request.setUserIds(ArgumentValue.omitted());
            request.setMetadata(
                    withMetadata
                            ? ArgumentValue.ofNullable(
                                    new ParticipantMetadataInputGraphQLDto(null, null, null, null, null, null))
                            : ArgumentValue.omitted());
            return request;
        }

        private void stubSingleUpdate(Game game, TeamInstance ti) {
            when(teamInstanceRepository.findGameIdById(ti.getId())).thenReturn(Optional.of(game.getId()));
            when(gameWriteGate.lockParentsOf(List.of(game.getId()))).thenReturn(parentLock(Set.of(), game));
            when(gameRepository.findWithLockById(game.getId())).thenReturn(Optional.of(game));
            when(teamInstanceRepository.findWithLockById(ti.getId())).thenReturn(Optional.of(ti));
            stubOwnershipResolve(game.getId(), 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void updateTeamInstance_locksGameBeforeLoadingTeamInstanceOrAuthorizing() {
            Game game = game(GameStatus.FINALIZED, 5L);
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, SCORES_AFTER);

            service.updateTeamInstance(scoreRequest(10L, true), TestConstants.principal(ACTOR_ID));

            InOrder order = inOrder(teamInstanceRepository, gameRepository, permissionService);
            order.verify(teamInstanceRepository).findGameIdById(10L);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
        }

        @Test
        void updateTeamInstance_rosterOnlyEdit_alsoLocksGame() {
            Game game = game(GameStatus.SCHEDULED, 5L);
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            UpdateTeamInstanceRequest request = scoreRequest(10L, false);
            request.setUserIds(ArgumentValue.ofNullable(Set.of(ACTOR_ID)));

            service.updateTeamInstance(request, TestConstants.principal(ACTOR_ID));

            verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void updateTeamInstance_unknownTeamInstance_throwsResourceNotFound_withoutLocking() {
            when(teamInstanceRepository.findGameIdById(99L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.updateTeamInstance(scoreRequest(99L, true), TestConstants.principal(ACTOR_ID)));
            verifyNoInteractions(gameRepository);
        }

        @Test
        void updateTeamInstance_finalizedLeagueGame_callsHookWithBeforeAfterAndActor() {
            Game game = game(GameStatus.FINALIZED, 5L);
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, SCORES_AFTER);

            service.updateTeamInstance(scoreRequest(10L, true), TestConstants.principal(ACTOR_ID));

            verify(gameScoreEditHook).afterTeamScoreEdit(1L, ACTOR_ID, SCORES_BEFORE, SCORES_AFTER);
        }

        @Test
        void updateTeamInstance_notFinalized_orCasual_orMetadataOmitted_noHookCall() {
            updateWithChangingScores(game(GameStatus.COMPLETE, 5L), true);
            updateWithChangingScores(game(GameStatus.FINALIZED, null), true);
            updateWithChangingScores(game(GameStatus.FINALIZED, 5L), false);

            verify(gameScoreEditHook, never()).afterTeamScoreEdit(any(), any(), any(), any());
        }

        private void updateWithChangingScores(Game game, boolean withMetadata) {
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, SCORES_AFTER);
            service.updateTeamInstance(scoreRequest(10L, withMetadata), TestConstants.principal(ACTOR_ID));
        }

        @Test
        void updateTeamInstance_scoresUnchanged_noHookCall() {
            Game game = game(GameStatus.FINALIZED, 5L);
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, Map.of(10L, 3, 11L, 1));

            service.updateTeamInstance(scoreRequest(10L, true), TestConstants.principal(ACTOR_ID));

            verify(gameScoreEditHook, never()).afterTeamScoreEdit(any(), any(), any(), any());
        }

        @Test
        void updateTeamInstance_hookThrows_propagates() {
            Game game = game(GameStatus.FINALIZED, 5L);
            TeamInstance ti = createTeamInstance(10L, game);
            stubSingleUpdate(game, ti);
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, SCORES_AFTER);
            doThrow(new IllegalStateException("audit failed"))
                    .when(gameScoreEditHook)
                    .afterTeamScoreEdit(any(), any(), any(), any());

            assertThrows(
                    IllegalStateException.class,
                    () -> service.updateTeamInstance(scoreRequest(10L, true), TestConstants.principal(ACTOR_ID)));
        }

        @Test
        void updateTeamInstances_twoTeamsOfOneFinalizedLeagueGame_callsHookOncePerGameAfterAllUpdates() {
            Game game = game(GameStatus.FINALIZED, 5L);
            TeamInstance ti1 = createTeamInstance(10L, game);
            TeamInstance ti2 = createTeamInstance(11L, game);
            stubBatchGameLock(Set.of(10L, 11L), game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L, 11L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1, ti2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));
            when(gameOutcomeService.getTeamScores(1L)).thenReturn(SCORES_BEFORE, SCORES_AFTER);

            service.updateTeamInstances(
                    List.of(scoreRequest(10L, true), scoreRequest(11L, true)), TestConstants.principal(ACTOR_ID));

            verify(gameScoreEditHook).afterTeamScoreEdit(1L, ACTOR_ID, SCORES_BEFORE, SCORES_AFTER);
        }
    }

    @Nested
    class UpdateTeamInstance {

        private void stubTeamInstance(Game game, GameParentLock parentLock) {
            when(teamInstanceRepository.findGameIdById(10L)).thenReturn(Optional.of(game.getId()));
            when(gameWriteGate.lockParentsOf(List.of(game.getId()))).thenReturn(parentLock);
            when(gameRepository.findWithLockById(game.getId())).thenReturn(Optional.of(game));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(createTeamInstance(10L, game)));
            stubOwnershipResolve(game.getId(), 1L);
        }

        private void stubReadOnly(Game game) {
            stubTeamInstance(game, parentLock(Set.of(game.getId()), game));
        }

        @Test
        void updateTeamInstance_locksTheParentBetweenTheScalarReadAndTheGameLock() {
            Game game = createGame(1L, 1L);
            stubTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));

            service.updateTeamInstance(teamRenameRequest(10L), TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate, gameRepository);
            order.verify(teamInstanceRepository).findGameIdById(10L);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void updateTeamInstance_onlyNameOrDescription_pushesAGameUpdateWhenOneChanges() {
            Game game = createGame(1L, 1L);
            stubTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateTeamInstanceRequest description = omittedTeamInstanceRequest(10L);
            description.setDescription(ArgumentValue.ofNullable("In blue"));

            service.updateTeamInstance(omittedTeamInstanceRequest(10L), TestConstants.principal(1L));
            verifyNoInteractions(gameEventPublisher);

            service.updateTeamInstance(teamRenameRequest(10L), TestConstants.principal(1L));
            service.updateTeamInstance(teamRenameRequest(10L), TestConstants.principal(1L));
            verify(gameEventPublisher, times(1)).pushGameUpdated(1L);

            service.updateTeamInstance(description, TestConstants.principal(1L));
            service.updateTeamInstance(description, TestConstants.principal(1L));
            verify(gameEventPublisher, times(2)).pushGameUpdated(1L);
            verify(gameEventPublisher, never()).publishAfterCommit(any());
        }

        @Test
        void updateTeamInstance_nameWithRosterOrScore_publishesOnlyTheSpecificEvent() {
            Game game = createGame(1L, 1L);
            stubTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateTeamInstanceRequest withRoster = teamRenameRequest(10L);
            withRoster.setUserIds(ArgumentValue.ofNullable(Set.of()));
            UpdateTeamInstanceRequest withScore = teamScoreRequest(10L);
            withScore.setDescription(ArgumentValue.ofNullable("In blue"));

            service.updateTeamInstance(withRoster, TestConstants.principal(1L));
            service.updateTeamInstance(withScore, TestConstants.principal(1L));

            verify(gameEventPublisher).publishAfterCommit(any(TeamRosterUpdatedEvent.class));
            verify(gameEventPublisher).publishAfterCommit(any(GameScoreUpdatedEvent.class));
            verify(gameEventPublisher, never()).pushGameUpdated(any());
        }

        @Test
        void updateTeamInstance_readOnly_scoreEdit_throwsGameReadOnly_noMetadataWritten_noHook() {
            Game game = leagueGame(1L, 7L);
            game.setGameStatus(GameStatus.FINALIZED);
            stubReadOnly(game);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> service.updateTeamInstance(teamScoreRequest(10L), TestConstants.principal(1L)), 1L);
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
            verify(gameScoreEditHook, never()).afterTeamScoreEdit(any(), any(), any(), any());
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void updateTeamInstance_readOnly_renameOnly_throwsGameReadOnly() {
            stubReadOnly(leagueGame(1L, 7L));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> service.updateTeamInstance(teamRenameRequest(10L), TestConstants.principal(1L)), 1L);
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void updateTeamInstance_readOnly_emptyEdit_throwsGameReadOnly_notNoOp() {
            stubReadOnly(leagueGame(1L, 7L));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));

            assertReadOnly(
                    () -> service.updateTeamInstance(omittedTeamInstanceRequest(10L), TestConstants.principal(1L)), 1L);
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void updateTeamInstance_readOnly_managerOnlyModeNonManager_throwsGameReadOnly_notAccessDenied() {
            Game game = leagueGame(1L, 7L);
            game.setStatEntryMode(StatEntryMode.MANAGER_ONLY);
            stubReadOnly(game);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> service.updateTeamInstance(teamScoreRequest(10L), TestConstants.principal(3L)), 1L);
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
        }

        @Test
        void updateTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnly(leagueGame(1L, 7L));
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateTeamInstance(teamScoreRequest(10L), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).save(any());
        }

        @Test
        void updateTeamInstance_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubTeamInstance(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(() -> service.updateTeamInstance(teamScoreRequest(10L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(teamInstanceRepository, never()).save(any());
        }
    }

    @Nested
    class UpdateTeamInstances {

        private void stubTwoGames(Game game1, Game game2, Set<Long> readOnlyGameIds) {
            Set<Long> gameIds = Set.of(game1.getId(), game2.getId());
            when(teamInstanceRepository.findGameIdsByIdIn(Set.of(10L, 20L))).thenReturn(gameIds);
            when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(readOnlyGameIds, game1, game2));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)).thenReturn(List.of(game1, game2));
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L, 20L)), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createTeamInstance(10L, game1), createTeamInstance(20L, game2)),
                            p -> ScrollPosition.offset()));
            stubOwnershipResolve(game1.getId(), 1L);
            stubOwnershipResolve(game2.getId(), 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));
        }

        @Test
        void updateTeamInstances_locksParentsBeforeTheGamesInIdOrder() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of());

            service.updateTeamInstances(
                    List.of(teamScoreRequest(10L), teamScoreRequest(20L)), TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate, gameRepository);
            order.verify(teamInstanceRepository).findGameIdsByIdIn(Set.of(10L, 20L));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L));
        }

        @Test
        void updateTeamInstances_pushesAGameUpdateForAGameWhereOnlyANameChanged() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of());

            service.updateTeamInstances(
                    List.of(teamScoreRequest(10L), teamRenameRequest(20L)), TestConstants.principal(1L));
            service.updateTeamInstances(
                    List.of(omittedTeamInstanceRequest(10L), teamRenameRequest(20L)), TestConstants.principal(1L));

            verify(gameEventPublisher).publishAfterCommit(any(GameScoreUpdatedEvent.class));
            verify(gameEventPublisher).pushGameUpdated(2L);
            verify(gameEventPublisher, never()).pushGameUpdated(1L);
        }

        @Test
        void updateTeamInstances_oneReadOnlyGame_refusesTheWholeBatch_nothingWritten() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));

            assertReadOnly(
                    () -> service.updateTeamInstances(
                            List.of(teamScoreRequest(10L), teamScoreRequest(20L)), TestConstants.principal(1L)),
                    2L);
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void updateTeamInstances_namesTheLowestReadOnlyGame_acrossKinds() {
            stubTwoGames(leagueGame(9L, 7L), leagueGame(4L, 7L), Set.of(9L, 4L));

            assertReadOnly(
                    () -> service.updateTeamInstances(
                            List.of(teamScoreRequest(10L), teamRenameRequest(20L)), TestConstants.principal(1L)),
                    4L);
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void updateTeamInstances_namesTheLowestReadOnlyGame_acrossKinds_lowestCarriesScores() {
            stubTwoGames(leagueGame(9L, 7L), leagueGame(4L, 7L), Set.of(9L, 4L));

            assertReadOnly(
                    () -> service.updateTeamInstances(
                            List.of(teamRenameRequest(10L), teamScoreRequest(20L)), TestConstants.principal(1L)),
                    4L);
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void updateTeamInstances_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateTeamInstances(
                            List.of(teamScoreRequest(10L), teamScoreRequest(20L)), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void updateTeamInstances_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            stubTwoGames(game1, game2, Set.of());
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1));

            assertThatThrownBy(() -> service.updateTeamInstances(
                            List.of(teamScoreRequest(10L), teamScoreRequest(20L)), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(teamInstanceRepository, never()).saveAll(any());
        }

        @Test
        void updateTeamInstances_locksDistinctGamesBeforeLoadingTeamInstances() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            TeamInstance ti10 = createTeamInstance(10L, game2);
            TeamInstance ti20 = createTeamInstance(20L, game1);
            when(teamInstanceRepository.findGameIdsByIdIn(Set.of(10L, 20L))).thenReturn(Set.of(1L, 2L));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L))).thenReturn(List.of(game1, game2));
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L, 20L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti10, ti20), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubOwnershipResolve(2L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));

            service.updateTeamInstances(
                    List.of(nameRequest(10L, "Ten"), nameRequest(20L, "Twenty")), TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameRepository);
            order.verify(teamInstanceRepository).findGameIdsByIdIn(Set.of(10L, 20L));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L));
            order.verify(teamInstanceRepository).findWithLockByIdInOrderByIdAsc(Set.of(10L, 20L));
            order.verify(teamInstanceRepository).findWithGameByIdIn(eq(Set.of(10L, 20L)), any(), any(), any());
        }

        @Test
        void updateTeamInstances_oneTeamMissing_notFound_nothingSavedOrPublished() {
            Set<Long> ids = Set.of(10L, 20L, 30L);
            Game game = createGame(1L, 1L);
            stubBatchGameLock(ids, game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(ids), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createTeamInstance(10L, game), createTeamInstance(20L, game)),
                            p -> ScrollPosition.offset()));

            assertThatThrownBy(() -> service.updateTeamInstances(
                            List.of(teamScoreRequest(10L), teamScoreRequest(30L), teamRenameRequest(20L)),
                            TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException("team-instance", "id", 30L).getMessage());
            verify(teamInstanceRepository, never()).saveAll(any());
            verifyNoInteractions(gameEventPublisher, participantMetadataService);
        }

        private UpdateTeamInstanceRequest nameRequest(Long id, String name) {
            UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
            request.setId(id);
            request.setName(ArgumentValue.ofNullable(name));
            request.setDescription(ArgumentValue.omitted());
            request.setUserIds(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            return request;
        }

        @Test
        void updatesAll() {
            Game game = createGame(1L, 1L);
            TeamInstance ti1 = createTeamInstance(10L, game);
            TeamInstance ti2 = createTeamInstance(11L, game);
            stubBatchGameLock(Set.of(10L, 11L), game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L, 11L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1, ti2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));

            UpdateTeamInstanceRequest req1 = new UpdateTeamInstanceRequest();
            req1.setId(10L);
            req1.setName(ArgumentValue.ofNullable("New Name 1"));
            req1.setDescription(ArgumentValue.omitted());
            req1.setUserIds(ArgumentValue.omitted());
            req1.setMetadata(ArgumentValue.omitted());
            UpdateTeamInstanceRequest req2 = new UpdateTeamInstanceRequest();
            req2.setId(11L);
            req2.setName(ArgumentValue.ofNullable("New Name 2"));
            req2.setDescription(ArgumentValue.omitted());
            req2.setUserIds(ArgumentValue.omitted());
            req2.setMetadata(ArgumentValue.omitted());

            List<TeamInstance> result = service.updateTeamInstances(List.of(req1, req2), TestConstants.principal(1L));

            assertEquals(2, result.size());
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            TeamInstance ti1 = createTeamInstance(10L, game);
            stubBatchGameLock(Set.of(10L), game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateTeamInstanceRequest req = new UpdateTeamInstanceRequest();
            req.setId(10L);
            req.setName(ArgumentValue.omitted());
            req.setDescription(ArgumentValue.omitted());
            req.setUserIds(ArgumentValue.omitted());
            req.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateTeamInstances(List.of(req), TestConstants.principal(1L)));
        }
    }

    @Nested
    class UpdateIndividualParticipant {

        @Test
        void updates() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithGameById(100L)).thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            IndividualParticipant result = service.updateIndividualParticipant(request, TestConstants.principal(1L));

            assertNotNull(result);
            assertEquals(100L, result.getId());
        }

        @Test
        void authorizationCheck_passesEnricher() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithGameById(100L)).thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            service.updateIndividualParticipant(request, TestConstants.principal(1L));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
            assertTrue(attrs.containsKey("participant_user_id"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithGameById(100L)).thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(individualParticipantRepository.findAuthRowsByIdIn(List.of(999L)))
                    .thenReturn(List.of());

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(999L);
            request.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.updateIndividualParticipant(request, TestConstants.principal(1L)));
        }

        @Test
        void updateIndividualParticipant_locksTheParentBeforeTheLoad_readOnly_throws() {
            Game game = leagueGame(1L, 7L);
            when(gameWriteGate.lockParentsOf(Set.of(1L))).thenReturn(parentLock(Set.of(1L), game));
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(
                    () -> service.updateIndividualParticipant(
                            individualScoreRequest(100L), TestConstants.principal(1L)),
                    1L);

            InOrder order = inOrder(individualParticipantRepository, permissionService, gameWriteGate);
            order.verify(individualParticipantRepository).findAuthRowsByIdIn(List.of(100L));
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(individualParticipantRepository).findWithGameById(100L);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipant_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            when(gameWriteGate.lockParentsOf(Set.of(1L))).thenReturn(parentLock(Set.of(1L), game));
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipant(
                            individualScoreRequest(100L), TestConstants.principal(3L)));
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipant_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            when(gameWriteGate.lockParentsOf(Set.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, createGame(1L, 1L), 10L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(() -> service.updateIndividualParticipant(
                            individualScoreRequest(100L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedCheck();
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipant_groupGame_locksTheGameBeforeLoadingTheParticipant() {
            Game game = createGame(1L, 1L);
            game.setGroupId(5L);
            when(gameWriteGate.lockParentsOf(Set.of(1L))).thenReturn(parentLock(Set.of(), game));
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateIndividualParticipant(individualScoreRequest(100L), TestConstants.principal(1L));

            InOrder order =
                    inOrder(gameWriteGate, gameRepository, individualParticipantRepository, participantMetadataService);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(individualParticipantRepository).findWithGameById(100L);
            order.verify(participantMetadataService).updateIndividualMetadata(eq(100L), any(), any());
        }
    }

    @Nested
    class UpdateIndividualParticipants {

        @Test
        void updatesAll() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, 10L);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, 11L);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest req1 = new UpdateIndividualParticipantRequest();
            req1.setId(100L);
            req1.setMetadata(ArgumentValue.omitted());
            UpdateIndividualParticipantRequest req2 = new UpdateIndividualParticipantRequest();
            req2.setId(101L);
            req2.setMetadata(ArgumentValue.omitted());

            List<IndividualParticipant> result =
                    service.updateIndividualParticipants(List.of(req1, req2), TestConstants.principal(1L));

            assertEquals(2, result.size());
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest req = new UpdateIndividualParticipantRequest();
            req.setId(100L);
            req.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipants(List.of(req), TestConstants.principal(1L)));
        }

        private void stubTwoGames(Game game1, Game game2, Set<Long> readOnlyGameIds) {
            Set<Long> gameIds = Set.of(game1.getId(), game2.getId());
            when(individualParticipantRepository.findAuthRowsByIdIn(Set.of(100L, 200L)))
                    .thenReturn(List.of(
                            new ParticipantRow(100L, game1.getId(), 10L),
                            new ParticipantRow(200L, game2.getId(), 20L)));
            when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(readOnlyGameIds, game1, game2));
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(
                                    createIndividualParticipant(100L, game1, 10L),
                                    createIndividualParticipant(200L, game2, 20L)),
                            p -> ScrollPosition.offset()));
            stubOwnershipResolve(game1.getId(), 1L);
            stubOwnershipResolve(game2.getId(), 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
        }

        @Test
        void updateIndividualParticipants_locksTheParentsBeforeTheLoad() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of());

            service.updateIndividualParticipants(
                    List.of(individualScoreRequest(100L), individualScoreRequest(200L)), TestConstants.principal(1L));

            InOrder order = inOrder(individualParticipantRepository, permissionService, gameWriteGate);
            order.verify(individualParticipantRepository).findAuthRowsByIdIn(Set.of(100L, 200L));
            order.verify(permissionService).hasPermission(any(PermissionPrincipal.class), anyList());
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(individualParticipantRepository)
                    .findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any());
        }

        @Test
        void updateIndividualParticipants_readOnly_refusesTheWholeBatch() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));

            assertReadOnly(
                    () -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(200L)),
                            TestConstants.principal(1L)),
                    2L);
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipants_namesTheLowestReadOnlyGame() {
            stubTwoGames(leagueGame(9L, 7L), leagueGame(4L, 7L), Set.of(9L, 4L));

            assertReadOnly(
                    () -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(200L)),
                            TestConstants.principal(1L)),
                    4L);
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipants_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(200L)),
                            TestConstants.principal(3L)));
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipants_emptyInput_takesNoLock_returnsEmpty() {
            List<IndividualParticipant> result =
                    service.updateIndividualParticipants(List.of(), TestConstants.principal(1L));

            assertThat(result).isEmpty();
            verifyNoInteractions(permissionService, gameWriteGate, participantMetadataService);
        }

        @Test
        void updateIndividualParticipants_samePlayerTwice_illegalArgument_beforeAnyRead() {
            assertThatThrownBy(() -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(100L)),
                            TestConstants.principal(1L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("A batch may name each individual participant once");
            verifyNoInteractions(
                    individualParticipantRepository, permissionService, gameWriteGate, participantMetadataService);
        }

        @Test
        void updateIndividualParticipants_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            stubTwoGames(game1, game2, Set.of());
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1));

            assertThatThrownBy(() -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(200L)),
                            TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedBatchCheck();
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
        }

        @Test
        void updateIndividualParticipants_oneParticipantMissing_notFound_onceTheOthersAreAllowed() {
            when(individualParticipantRepository.findAuthRowsByIdIn(Set.of(100L, 200L)))
                    .thenReturn(List.of(new ParticipantRow(100L, 1L, 10L)));
            stubOwnershipResolve(1L, 1L);
            List<UpdateIndividualParticipantRequest> requests =
                    List.of(individualScoreRequest(100L), individualScoreRequest(200L));

            stubPermissionDenied(PlaygroundResourceAction.UPDATE);
            assertThatThrownBy(() -> service.updateIndividualParticipants(requests, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            assertThatThrownBy(() -> service.updateIndividualParticipants(requests, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException("individual-participant", "id", 200L).getMessage());
            verifyNoInteractions(gameWriteGate, gameEventPublisher, participantMetadataService);
        }

        @Test
        void updateIndividualParticipants_oneParticipantGoneAfterTheLock_notFound_nothingSavedOrPublished() {
            stubTwoGames(createGame(1L, 1L), createGame(2L, 1L), Set.of());
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createIndividualParticipant(100L, createGame(1L, 1L), 10L)),
                            p -> ScrollPosition.offset()));

            assertThatThrownBy(() -> service.updateIndividualParticipants(
                            List.of(individualScoreRequest(100L), individualScoreRequest(200L)),
                            TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException("individual-participant", "id", 200L).getMessage());
            verifyOnlyTheUnlockedBatchCheck();
            verifyNoInteractions(gameEventPublisher, participantMetadataService);
        }

        @Test
        void updateIndividualParticipants_locksEveryGameInIdOrder() {
            Game league = leagueGame(1L, 7L);
            Game standalone = createGame(2L, 1L);
            Game group = createGame(4L, 1L);
            group.setGroupId(5L);
            Set<Long> participantIds = Set.of(100L, 200L, 400L);
            Set<Long> gameIds = Set.of(1L, 2L, 4L);
            when(individualParticipantRepository.findAuthRowsByIdIn(participantIds))
                    .thenReturn(List.of(
                            new ParticipantRow(100L, 1L, 10L),
                            new ParticipantRow(200L, 2L, 20L),
                            new ParticipantRow(400L, 4L, 40L)));
            when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(Set.of(), league, standalone, group));
            when(individualParticipantRepository.findWithGameByIdIn(eq(participantIds), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(
                                    createIndividualParticipant(100L, league, 10L),
                                    createIndividualParticipant(200L, standalone, 20L),
                                    createIndividualParticipant(400L, group, 40L)),
                            p -> ScrollPosition.offset()));
            for (Long gameId : gameIds) {
                stubOwnershipResolve(gameId, 1L);
            }
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateIndividualParticipants(
                    List.of(individualScoreRequest(100L), individualScoreRequest(200L), individualScoreRequest(400L)),
                    TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, individualParticipantRepository);
            order.verify(gameWriteGate).lockParentsOf(gameIds);
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(gameIds);
            order.verify(individualParticipantRepository).findWithGameByIdIn(eq(participantIds), any(), any(), any());
            verify(gameRepository, never()).findWithLockById(any());
        }
    }

    @Nested
    class RecordedGameScore {

        private static final Long OWNER_ID = 1L;
        private static final Long EDITOR_ID = 2L;
        private static final Long PLAYER_ID = 10L;

        @Test
        void recordedSingles_playerUpdatesOwnScore_isForbidden() {
            stubSinglesParticipant(recordedSingles());

            assertThatThrownBy(() -> service.updateIndividualParticipant(
                            individualScoreRequest(100L), TestConstants.principal(PLAYER_ID)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Only the game's organizers can change the score of a recorded game");
            verify(participantMetadataService, never()).updateIndividualMetadata(any(), any(), any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void recordedSingles_ownerOrEditorUpdatesScore_isAllowed() {
            stubSinglesParticipant(recordedSingles());

            service.updateIndividualParticipant(individualScoreRequest(100L), TestConstants.principal(OWNER_ID));
            service.updateIndividualParticipant(individualScoreRequest(100L), TestConstants.principal(EDITOR_ID));

            verify(participantMetadataService, times(2))
                    .updateIndividualMetadata(eq(100L), eq(SportType.TENNIS), any());
        }

        @Test
        void plannedSelfReportSingles_playerUpdatesOwnScore_stillAllowed() {
            stubSinglesParticipant(selfReportSingles());

            service.updateIndividualParticipant(individualScoreRequest(100L), TestConstants.principal(PLAYER_ID));

            verify(participantMetadataService).updateIndividualMetadata(eq(100L), eq(SportType.TENNIS), any());
        }

        private Game selfReportSingles() {
            Game game = createGame(1L, OWNER_ID);
            game.setSportType(SportType.TENNIS);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setStatEntryMode(StatEntryMode.SELF_REPORT);
            return game;
        }

        private Game recordedSingles() {
            Game game = selfReportSingles();
            game.setVisibility(GameVisibility.PRIVATE);
            game.setOrigin(GameOrigin.LOGGED);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            return game;
        }

        private void stubSinglesParticipant(Game game) {
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, PLAYER_ID)));
            when(gameOwnershipResolver.resolve(game.getId()))
                    .thenReturn(new GameOwnershipResolver.GameOwnership(OWNER_ID, List.of(EDITOR_ID)));
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
        }
    }

    @Nested
    class ScoreRecordedFlag {

        private static final Long GAME_ID = 1L;

        @Test
        void scoreUpdate_onAnUnscoredRecordedGame_setsScoreRecorded() {
            assertThat(updateTeam(unscoredRecorded(), teamScoreRequest(10L)).isScoreRecorded())
                    .as("updateTeamInstance")
                    .isTrue();
            assertThat(updateTeams(unscoredRecorded(), teamScoreRequest(10L)).isScoreRecorded())
                    .as("updateTeamInstances")
                    .isTrue();
            assertThat(updateSingles(unscoredRecorded()).isScoreRecorded())
                    .as("updateIndividualParticipant")
                    .isTrue();
            assertThat(updateSinglesBatch(unscoredRecorded()).isScoreRecorded())
                    .as("updateIndividualParticipants")
                    .isTrue();
        }

        @Test
        void scoreUpdate_onAScoredGame_neverTouchesTheFlag() {
            List<Game> games = List.of(
                    updateTeam(spy(scoredRecorded()), teamScoreRequest(10L)),
                    updateTeams(spy(scoredRecorded()), teamScoreRequest(10L)),
                    updateSingles(spy(scoredRecorded())),
                    updateSinglesBatch(spy(scoredRecorded())));

            verify(participantMetadataService, times(2)).updateTeamMetadata(eq(10L), any(), any());
            verify(participantMetadataService, times(2)).updateIndividualMetadata(eq(100L), any(), any());
            for (Game game : games) {
                verify(game, never()).setScoreRecorded(anyBoolean());
            }
        }

        @Test
        void nameOnlyTeamUpdate_leavesTheFlagFalse() {
            assertThat(updateTeam(unscoredRecorded(), teamRenameRequest(10L)).isScoreRecorded())
                    .as("updateTeamInstance")
                    .isFalse();
            assertThat(updateTeams(unscoredRecorded(), teamRenameRequest(10L)).isScoreRecorded())
                    .as("updateTeamInstances")
                    .isFalse();
            verify(participantMetadataService, never()).updateTeamMetadata(any(), any(), any());
        }

        @Test
        void wrongSportArm_flagStaysFalse() {
            IllegalArgumentException wrongArm = new IllegalArgumentException("Tennis metadata expected");
            doThrow(wrongArm).when(participantMetadataService).updateTeamMetadata(any(), any(), any());
            doThrow(wrongArm).when(participantMetadataService).updateIndividualMetadata(any(), any(), any());
            Game team = unscoredRecorded();
            Game teams = unscoredRecorded();
            Game singles = unscoredRecorded();
            Game singlesBatch = unscoredRecorded();

            assertThatThrownBy(() -> updateTeam(team, teamScoreRequest(10L))).isSameAs(wrongArm);
            assertThatThrownBy(() -> updateTeams(teams, teamScoreRequest(10L))).isSameAs(wrongArm);
            assertThatThrownBy(() -> updateSingles(singles)).isSameAs(wrongArm);
            assertThatThrownBy(() -> updateSinglesBatch(singlesBatch)).isSameAs(wrongArm);

            assertThat(List.of(team, teams, singles, singlesBatch)).noneMatch(Game::isScoreRecorded);
        }

        private Game unscoredRecorded() {
            Game game = scoredRecorded();
            game.setScoreRecorded(false);
            return game;
        }

        private Game scoredRecorded() {
            Game game = createGame(GAME_ID, 1L);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setStatEntryMode(StatEntryMode.SELF_REPORT);
            game.setVisibility(GameVisibility.PRIVATE);
            game.setOrigin(GameOrigin.LOGGED);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            return game;
        }

        private Game updateTeam(Game game, UpdateTeamInstanceRequest request) {
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(game));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(createTeamInstance(10L, game)));
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));
            stubOwnershipResolve(GAME_ID, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateTeamInstance(request, TestConstants.principal(1L));
            return game;
        }

        private Game updateTeams(Game game, UpdateTeamInstanceRequest request) {
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(createTeamInstance(10L, game)), p -> ScrollPosition.offset()));
            stubOwnershipResolve(GAME_ID, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateTeamInstances(List.of(request), TestConstants.principal(1L));
            return game;
        }

        private Game updateSingles(Game game) {
            when(individualParticipantRepository.findWithGameById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(GAME_ID, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateIndividualParticipant(individualScoreRequest(100L), TestConstants.principal(1L));
            return game;
        }

        private Game updateSinglesBatch(Game game) {
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(createIndividualParticipant(100L, game, 10L)), p -> ScrollPosition.offset()));
            stubOwnershipResolve(GAME_ID, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);

            service.updateIndividualParticipants(List.of(individualScoreRequest(100L)), TestConstants.principal(1L));
            return game;
        }
    }

    @Nested
    class DeleteIndividualParticipant {

        @Test
        void deletes() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithLockById(100L)).thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(100L, TestConstants.principal(1L));

            assertTrue(result.isPresent());
            verify(individualParticipantRepository).delete(ip);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithLockById(100L)).thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipant(100L, TestConstants.principal(1L)));
        }

        @Test
        void notFound_returnsEmpty() {
            when(individualParticipantRepository.findAuthRowsByIdIn(List.of(999L)))
                    .thenReturn(List.of());

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(999L, TestConstants.principal(1L));

            assertTrue(result.isEmpty());
            verify(individualParticipantRepository, never()).delete(any());
        }

        @Test
        void deleteIndividualParticipant_locksTheParentBeforeTheLoad() {
            Game game = createGame(1L, 1L);
            stubParticipant(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteIndividualParticipant(100L, TestConstants.principal(1L));

            InOrder order = inOrder(individualParticipantRepository, gameWriteGate);
            order.verify(individualParticipantRepository).findGameIdsByIdIn(List.of(100L));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(individualParticipantRepository).findWithLockById(100L);
        }

        @Test
        void deleteIndividualParticipant_readOnly_throws_nothingDeleted_noLivestreamEnded() {
            Game game = leagueGame(1L, 7L);
            stubParticipant(game, parentLock(Set.of(1L), game));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertReadOnly(() -> service.deleteIndividualParticipant(100L, TestConstants.principal(1L)), 1L);
            verify(individualParticipantRepository, never()).delete(any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void deleteIndividualParticipant_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            stubParticipant(game, parentLock(Set.of(1L), game));
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipant(100L, TestConstants.principal(3L)));
            verify(individualParticipantRepository, never()).delete(any());
        }

        @Test
        void deleteIndividualParticipant_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubParticipant(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> service.deleteIndividualParticipant(100L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedCheck();
            verify(individualParticipantRepository, never()).delete(any());
        }

        private void stubParticipant(Game game, GameParentLock parentLock) {
            when(individualParticipantRepository.findGameIdsByIdIn(List.of(100L)))
                    .thenReturn(Set.of(game.getId()));
            when(gameWriteGate.lockParentsOf(Set.of(game.getId()))).thenReturn(parentLock);
            when(individualParticipantRepository.findWithLockById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(game.getId(), 1L);
        }
    }

    @Nested
    class DeleteIndividualParticipants {

        @Test
        void deletesAll() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, 10L);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, 11L);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(100L, 101L), TestConstants.principal(1L));

            assertEquals(2, result.size());
            verify(individualParticipantRepository).deleteAll(List.of(ip1, ip2));
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip = createIndividualParticipant(100L, game, 10L);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipants(Set.of(100L), TestConstants.principal(1L)));
        }

        @Test
        void endsLivestreamsForAllParticipants() {
            Game game = createGame(1L, 1L);
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, 1L);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, 2L);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteIndividualParticipants(Set.of(100L, 101L), TestConstants.principal(1L));

            verify(gameMediaService).endLivestreamByUserAndGame(eq(1L), eq(1L));
            verify(gameMediaService).endLivestreamByUserAndGame(eq(2L), eq(1L));
        }

        @Test
        void notFound_returnsEmpty() {
            when(individualParticipantRepository.findAuthRowsByIdIn(Set.of(999L)))
                    .thenReturn(List.of());
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(999L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));

            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(999L), TestConstants.principal(1L));

            assertTrue(result.isEmpty());
        }

        private void stubTwoGames(Game game1, Game game2, Set<Long> readOnlyGameIds) {
            Set<Long> gameIds = Set.of(game1.getId(), game2.getId());
            when(individualParticipantRepository.findAuthRowsByIdIn(Set.of(100L, 200L)))
                    .thenReturn(List.of(
                            new ParticipantRow(100L, game1.getId(), 10L),
                            new ParticipantRow(200L, game2.getId(), 20L)));
            when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(readOnlyGameIds, game1, game2));
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(
                                    createIndividualParticipant(100L, game1, 10L),
                                    createIndividualParticipant(200L, game2, 20L)),
                            p -> ScrollPosition.offset()));
            stubOwnershipResolve(game1.getId(), 1L);
            stubOwnershipResolve(game2.getId(), 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);
        }

        @Test
        void deleteIndividualParticipants_locksTheParentsBeforeTheLoad() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of());

            service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(1L));

            InOrder order = inOrder(individualParticipantRepository, gameWriteGate);
            order.verify(individualParticipantRepository).findAuthRowsByIdIn(Set.of(100L, 200L));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(individualParticipantRepository).findWithLockByIdInOrderByIdAsc(Set.of(100L, 200L));
            order.verify(individualParticipantRepository)
                    .findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any());
        }

        @Test
        void deleteIndividualParticipants_oneReadOnlyGame_refusesTheBatch() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));

            assertReadOnly(
                    () -> service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(1L)), 2L);
            verify(individualParticipantRepository, never()).deleteAll(any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void deleteIndividualParticipants_namesTheLowestReadOnlyGame() {
            stubTwoGames(leagueGame(9L, 7L), leagueGame(4L, 7L), Set.of(9L, 4L));

            assertReadOnly(
                    () -> service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(1L)), 4L);
            verify(individualParticipantRepository, never()).deleteAll(any());
        }

        @Test
        void deleteIndividualParticipants_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(3L)));
            verify(individualParticipantRepository, never()).deleteAll(any());
        }

        @Test
        void deleteIndividualParticipants_emptyInput_takesNoLock_returnsEmpty() {
            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(), TestConstants.principal(1L));

            assertThat(result).isEmpty();
            verifyNoInteractions(gameWriteGate, gameMediaService);
            verify(individualParticipantRepository, never()).findWithGameByIdIn(any(), any(), any(), any());
        }

        @Test
        void deleteIndividualParticipants_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            stubTwoGames(game1, game2, Set.of());
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1));

            assertThatThrownBy(
                            () -> service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedBatchCheck();
            verify(individualParticipantRepository, never()).deleteAll(any());
        }
    }

    @Nested
    class DeleteTeamInstance {

        @Test
        void deletes() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<TeamInstance> result = service.deleteTeamInstance(10L, TestConstants.principal(1L));

            assertTrue(result.isPresent());
            verify(teamInstanceRepository).deleteById(10L);
            verifyOneRemovalEventEach(10L);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class, () -> service.deleteTeamInstance(10L, TestConstants.principal(1L)));
        }

        @Test
        void notFound_returnsEmpty() {
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(999L))).thenReturn(List.of());
            when(teamInstanceRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            Optional<TeamInstance> result = service.deleteTeamInstance(999L, TestConstants.principal(1L));

            assertTrue(result.isEmpty());
            verify(teamInstanceRepository, never()).deleteById(any());
        }

        @Test
        void endsLivestreamsForUsersInTeam() {
            Game game = createGame(1L, 1L);
            PlaygroundUser user1 = createUser(1L);
            PlaygroundUser user2 = createUser(2L);
            TeamInstance ti = createTeamInstance(20L, game);
            ti.setRoster(new HashSet<>(Set.of(user1, user2)));
            when(teamInstanceRepository.findWithLockById(20L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstance(20L, TestConstants.principal(1L));

            verify(gameMediaService).endLivestreamByUserAndGame(eq(1L), eq(1L));
            verify(gameMediaService).endLivestreamByUserAndGame(eq(2L), eq(1L));
        }

        @Test
        void deleteTeamInstance_locksTheParentBeforeTheLoad() {
            Game game = createGame(1L, 1L);
            stubTeam(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstance(10L, TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate);
            order.verify(teamInstanceRepository).findGameIdsByIdIn(List.of(10L));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(teamInstanceRepository).findWithLockById(10L);
        }

        @Test
        void deleteTeamInstance_readOnly_throws_nothingDeleted() {
            Game game = leagueGame(1L, 7L);
            stubTeam(game, parentLock(Set.of(1L), game));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertReadOnly(() -> service.deleteTeamInstance(10L, TestConstants.principal(1L)), 1L);
            verify(teamInstanceRepository, never()).deleteById(any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void deleteTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            Game game = leagueGame(1L, 7L);
            stubTeam(game, parentLock(Set.of(1L), game));
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class, () -> service.deleteTeamInstance(10L, TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).deleteById(any());
        }

        @Test
        void deleteTeamInstance_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubTeam(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> service.deleteTeamInstance(10L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedCheck();
            verify(teamInstanceRepository, never()).deleteById(any());
        }

        private void stubTeam(Game game, GameParentLock parentLock) {
            TeamInstance ti = createTeamInstance(10L, game);
            ti.setRoster(new HashSet<>(Set.of(createUser(2L))));
            when(teamInstanceRepository.findGameIdsByIdIn(List.of(10L))).thenReturn(Set.of(game.getId()));
            when(gameWriteGate.lockParentsOf(Set.of(game.getId()))).thenReturn(parentLock);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(game.getId(), 1L);
        }
    }

    @Nested
    class DeleteTeamInstances {

        @Test
        void deletesAll() {
            Game game = createGame(1L, 1L);
            TeamInstance ti1 = createTeamInstance(10L, game);
            TeamInstance ti2 = createTeamInstance(11L, game);
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L, 11L)))
                    .thenReturn(List.of(ti1, ti2));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<TeamInstance> result = service.deleteTeamInstances(Set.of(10L, 11L), TestConstants.principal(1L));

            assertEquals(2, result.size());
            verify(teamInstanceRepository).deleteAllById(Set.of(10L, 11L));
            verifyOneRemovalEventEach(10L, 11L);
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L)))
                    .thenReturn(List.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteTeamInstances(Set.of(10L), TestConstants.principal(1L)));
        }

        @Test
        void endsLivestreamsForAllUsersInDeletedTeams() {
            Game game = createGame(1L, 1L);
            PlaygroundUser user1 = createUser(1L);
            PlaygroundUser user2 = createUser(2L);
            TeamInstance ti1 = createTeamInstance(20L, game);
            ti1.setRoster(new HashSet<>(Set.of(user1)));
            TeamInstance ti2 = createTeamInstance(21L, game);
            ti2.setRoster(new HashSet<>(Set.of(user2)));
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(20L, 21L)))
                    .thenReturn(List.of(ti1, ti2));
            stubOwnershipResolve(1L, 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstances(Set.of(20L, 21L), TestConstants.principal(1L));

            verify(gameMediaService).endLivestreamByUserAndGame(eq(1L), eq(1L));
            verify(gameMediaService).endLivestreamByUserAndGame(eq(2L), eq(1L));
        }

        private void stubTwoGames(Game game1, Game game2, Set<Long> readOnlyGameIds) {
            Set<Long> gameIds = Set.of(game1.getId(), game2.getId());
            TeamInstance ti10 = createTeamInstance(10L, game1);
            ti10.setRoster(new HashSet<>(Set.of(createUser(1L))));
            TeamInstance ti20 = createTeamInstance(20L, game2);
            ti20.setRoster(new HashSet<>(Set.of(createUser(2L))));
            when(teamInstanceRepository.findRosterRowsByIdIn(Set.of(10L, 20L)))
                    .thenReturn(List.of(new RosterRow(10L, game1.getId(), 1L), new RosterRow(20L, game2.getId(), 2L)));
            when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(readOnlyGameIds, game1, game2));
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L, 20L)))
                    .thenReturn(List.of(ti10, ti20));
            stubOwnershipResolve(game1.getId(), 1L);
            stubOwnershipResolve(game2.getId(), 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);
        }

        @Test
        void deleteTeamInstances_locksTheParentsBeforeTheLoad() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of());

            service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(Set.of(10L, 20L));
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(teamInstanceRepository).findWithLockByIdInOrderByIdAsc(Set.of(10L, 20L));
            order.verify(teamInstanceRepository).findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L, 20L));
        }

        @Test
        void deleteTeamInstances_oneReadOnlyGame_refusesTheBatch() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));

            assertReadOnly(() -> service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(1L)), 2L);
            verify(teamInstanceRepository, never()).deleteAllById(any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void deleteTeamInstances_namesTheLowestReadOnlyGame() {
            stubTwoGames(leagueGame(9L, 7L), leagueGame(4L, 7L), Set.of(9L, 4L));

            assertReadOnly(() -> service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(1L)), 4L);
            verify(teamInstanceRepository, never()).deleteAllById(any());
        }

        @Test
        void deleteTeamInstances_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubTwoGames(leagueGame(1L, 7L), leagueGame(2L, 8L), Set.of(2L));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).deleteAllById(any());
        }

        @Test
        void deleteTeamInstances_emptyInput_takesNoLock_returnsEmpty() {
            List<TeamInstance> result = service.deleteTeamInstances(Set.of(), TestConstants.principal(1L));

            assertThat(result).isEmpty();
            verifyNoInteractions(gameWriteGate, gameMediaService);
            verify(teamInstanceRepository, never()).findWithGameAndRosterByIdInOrderByIdAsc(any());
        }

        @Test
        void deleteTeamInstances_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            stubTwoGames(game1, game2, Set.of());
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1));

            assertThatThrownBy(() -> service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedBatchCheck();
            verify(teamInstanceRepository, never()).deleteAllById(any());
        }
    }

    @Nested
    class AddUserToTeamInstance {

        @Test
        void addsUser() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addUserToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(1);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            TeamInstance result = service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L));

            assertNotNull(result);
        }

        @Test
        void authorizationCheck_passesAddUserAction() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.ADD_USER, true));
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addUserToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(1);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L));

            assertTrue(captor.getValue().getResourceActions().contains(PlaygroundResourceAction.ADD_USER));
            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
        }

        @Test
        void authorizationCheck_carriesTheAddedUserAsTarget() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = teamWithRoster(game, 5L, 6L);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.ADD_USER, true));
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addUserToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(1);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            service.addUserToTeamInstance(10L, 20L, TestConstants.principal(9L));

            PermissionResource resource = captor.getValue().getResource();
            assertThat(resource.getId()).isEqualTo("10");
            assertThat(stringAttribute(resource, "target_user_id")).isEqualTo("20");
            assertThat(stringListAttribute(resource, "team_member_ids")).containsExactlyInAnyOrder("5", "6");
            verify(permissionService, never()).hasPermission(any(PermissionPrincipal.class), anyList());
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.ADD_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L)));
        }

        @Test
        void teamFull_throwsIllegalState() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.DOUBLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(teamInstanceRepository.addUserToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(0);
            when(teamInstanceRepository.existsByIdAndRoster_Id(10L, 20L)).thenReturn(false);

            assertThrows(
                    IllegalStateException.class,
                    () -> service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L)));
        }

        @Test
        void addUserToTeamInstance_readOnly_throwsGameReadOnly_beforeTheUserCheck_noInsert() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);

            assertReadOnly(() -> service.addUserToTeamInstance(10L, 20L, TestConstants.principal(20L)), 1L);
            verify(playgroundUserRepository, never()).existsById(any());
            verify(teamInstanceRepository, never()).addUserToTeamInstance(any(), any(), anyInt());
            verify(teamInstanceRepository, never()).addUserToTeamInstanceUncapped(any(), any());
        }

        @Test
        void addUserToTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionDenied(PlaygroundResourceAction.ADD_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addUserToTeamInstance(10L, 20L, TestConstants.principal(20L)));
            verify(teamInstanceRepository, never()).addUserToTeamInstance(any(), any(), anyInt());
        }
    }

    @Nested
    class AddUsersToTeamInstance {

        @Test
        void addUsersToTeamInstance_readOnly_throwsGameReadOnly_noInsert() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubBatchPermissionAllowed(PlaygroundResourceAction.ADD_USER);

            assertReadOnly(
                    () -> service.addUsersToTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(1L)), 1L);
            verify(playgroundUserRepository, never()).findIdsByIdIn(any());
            verify(teamInstanceRepository, never()).addUsersToTeamInstance(any(), any(), anyInt());
            verify(teamInstanceRepository, never()).addUsersToTeamInstanceUncapped(any(), any());
        }

        @Test
        void addUsersToTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubBatchPermissionDenied(PlaygroundResourceAction.ADD_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addUsersToTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).addUsersToTeamInstance(any(), any(), anyInt());
        }

        @Test
        void checksOneResourcePerTarget_withTheSameRoster() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(teamWithRoster(game, 5L)));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.ADD_USER, Set.of());
            when(playgroundUserRepository.findIdsByIdIn(Set.of(20L, 21L))).thenReturn(Set.of(20L, 21L));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addUsersToTeamInstance(eq(10L), eq(Set.of(20L, 21L)), anyInt()))
                    .thenReturn(2);

            service.addUsersToTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(9L));

            assertThat(checks).hasSize(2);
            assertThat(checks).extracting(check -> check.getResource().getId()).containsExactly("10#0", "10#1");
            assertThat(checks)
                    .extracting(check -> stringAttribute(check.getResource(), "target_user_id"))
                    .containsExactlyInAnyOrder("20", "21");
            assertThat(checks).allSatisfy(check -> {
                assertThat(check.getResourceActions()).containsExactly(PlaygroundResourceAction.ADD_USER);
                assertThat(stringListAttribute(check.getResource(), "team_member_ids"))
                        .containsExactly("5");
            });
            verify(permissionService, never())
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
        }

        @Test
        void oneTargetDenied_throwsAccessDenied_insertsNothing() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.ADD_USER, Set.of("21"));
            Set<Long> targets = new LinkedHashSet<>(List.of(20L, 21L));

            assertThatThrownBy(() -> service.addUsersToTeamInstance(10L, targets, TestConstants.principal(20L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot ADD_USER on team-instance");
            assertThat(checks)
                    .extracting(check -> stringAttribute(check.getResource(), "target_user_id"))
                    .containsExactly("20", "21");
            verify(playgroundUserRepository, never()).findIdsByIdIn(any());
            verify(teamInstanceRepository, never()).addUsersToTeamInstance(any(), any(), anyInt());
            verify(teamInstanceRepository, never()).addUsersToTeamInstanceUncapped(any(), any());
        }

        @Test
        void emptyInput_checksOneResourceWithoutTarget_thenThrowsIllegalArgument() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.ADD_USER, true));

            assertThatThrownBy(() -> service.addUsersToTeamInstance(10L, Set.of(), TestConstants.principal(1L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("userIds must not be empty");
            InOrder order = inOrder(gameWriteGate, teamInstanceRepository, permissionService);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(teamInstanceRepository).findWithLockById(10L);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            assertThat(captor.getValue().getResource().getId()).isEqualTo("10");
            assertThat(captor.getValue().getResource().getAttributes()).doesNotContainKey("target_user_id");
            verify(permissionService, never()).hasPermission(any(PermissionPrincipal.class), anyList());
        }

        @Test
        void addUsersToTeamInstance_emptyInput_locksTheParentAndTheTeamInstance_thenThrowsIllegalArgument() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);

            assertThatThrownBy(() -> service.addUsersToTeamInstance(10L, Set.of(), TestConstants.principal(1L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("userIds must not be empty");
            verify(gameWriteGate).lockParentsOf(List.of(1L));
            verify(teamInstanceRepository).findWithLockById(10L);
            verify(teamInstanceRepository, never()).addUsersToTeamInstance(any(), any(), anyInt());
        }
    }

    @Nested
    class SelfJoinOntoATeam {

        private static final Long GAME_ID = 1L;
        private static final Long OWNER_ID = 1L;
        private static final Long CALLER_ID = 20L;
        private static final PlaygroundPrincipal CALLER = TestConstants.principal(CALLER_ID);
        private static final String DENIED = "User cannot ADD_USER on team-instance";

        private Game game;

        @BeforeEach
        void stubTheTeam() {
            game = createGame(GAME_ID, OWNER_ID);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            stubBatchPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            when(playgroundUserRepository.existsById(any())).thenReturn(true);
            when(playgroundUserRepository.findIdsByIdIn(anyCollection()))
                    .thenAnswer(inv -> new HashSet<>(inv.<Collection<Long>>getArgument(0)));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
        }

        @Test
        void lockThenFreshMembershipReadThenBlockCheck_inOrder() {
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(teamWithRoster(game, CALLER_ID)));
            when(teamInstanceRepository.existsByIdAndRoster_Id(10L, CALLER_ID)).thenReturn(false);

            service.addUserToTeamInstance(10L, CALLER_ID, CALLER);

            InOrder order = inOrder(gameWriteGate, teamInstanceRepository, permissionService, selfJoinAcrossABlock);
            order.verify(gameWriteGate).lockParentsOf(List.of(GAME_ID));
            order.verify(teamInstanceRepository).findWithLockById(10L);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(teamInstanceRepository).existsByIdAndRoster_Id(10L, CALLER_ID);
            order.verify(selfJoinAcrossABlock)
                    .refuse(
                            GameAuthScope.of(game),
                            new GameOwnershipResolver.GameOwnership(OWNER_ID, List.of()),
                            CALLER_ID,
                            DENIED);
            order.verify(teamInstanceRepository).addUserToTeamInstanceUncapped(10L, CALLER_ID);
            verify(gameOwnershipResolver).resolve(GAME_ID);
        }

        @Test
        void refused_nothingInserted_noEvent() {
            doThrow(new AccessDeniedException(DENIED))
                    .when(selfJoinAcrossABlock)
                    .refuse(any(), any(), any(), any());

            assertThatThrownBy(() -> service.addUserToTeamInstance(10L, CALLER_ID, CALLER))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage(DENIED);
            assertThatThrownBy(() -> service.addUsersToTeamInstance(10L, Set.of(CALLER_ID, 21L), CALLER))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage(DENIED);
            verify(teamInstanceRepository, never()).addUserToTeamInstance(any(), any(), anyInt());
            verify(teamInstanceRepository, never()).addUserToTeamInstanceUncapped(any(), any());
            verify(teamInstanceRepository, never()).addUsersToTeamInstance(any(), any(), anyInt());
            verify(teamInstanceRepository, never()).addUsersToTeamInstanceUncapped(any(), any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void reAddOntoOwnTeam_freshReadFindsTheCaller_noBlockCheck() {
            when(teamInstanceRepository.existsByIdAndRoster_Id(10L, CALLER_ID)).thenReturn(true);

            TeamInstance result = service.addUserToTeamInstance(10L, CALLER_ID, CALLER);

            assertThat(result.getId()).isEqualTo(10L);
            verifyNoInteractions(selfJoinAcrossABlock);
            verify(teamInstanceRepository).addUserToTeamInstanceUncapped(10L, CALLER_ID);
            verify(gameEventPublisher).publishAfterCommit(any(TeamRosterUpdatedEvent.class));
        }

        @Test
        void addUsers_callerAmongTheIds_notOnTheTeam_blockCheckRuns() {
            service.addUsersToTeamInstance(10L, Set.of(CALLER_ID, 21L), CALLER);

            verify(teamInstanceRepository).existsByIdAndRoster_Id(10L, CALLER_ID);
            verify(selfJoinAcrossABlock)
                    .refuse(
                            GameAuthScope.of(game),
                            new GameOwnershipResolver.GameOwnership(OWNER_ID, List.of()),
                            CALLER_ID,
                            DENIED);
        }

        @Test
        void addingSomeoneElse_noMembershipReadForTheCaller_noBlockCheck() {
            service.addUserToTeamInstance(10L, 21L, CALLER);
            service.addUsersToTeamInstance(10L, Set.of(21L, 22L), CALLER);

            verify(teamInstanceRepository, never()).existsByIdAndRoster_Id(10L, CALLER_ID);
            verifyNoInteractions(selfJoinAcrossABlock);
        }

        @Test
        void policyDenied_neverReachesTheBlockCheck() {
            stubPermissionDenied(PlaygroundResourceAction.ADD_USER);
            stubBatchPermissionDenied(PlaygroundResourceAction.ADD_USER);

            assertThatThrownBy(() -> service.addUserToTeamInstance(10L, CALLER_ID, CALLER))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.addUsersToTeamInstance(10L, Set.of(CALLER_ID, 21L), CALLER))
                    .isInstanceOf(AccessDeniedException.class);
            verify(teamInstanceRepository, never()).existsByIdAndRoster_Id(any(), any());
            verifyNoInteractions(selfJoinAcrossABlock);
        }

        @Test
        void removingThemself_noBlockCheck() {
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);
            stubBatchPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            service.removeUserFromTeamInstance(10L, CALLER_ID, CALLER);
            service.removeUsersFromTeamInstance(10L, Set.of(CALLER_ID, 21L), CALLER);

            verifyNoInteractions(selfJoinAcrossABlock);
        }
    }

    @Nested
    class RemoveUserFromTeamInstance {

        @Test
        void removesUser() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            TeamInstance result = service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L));

            assertNotNull(result);
            verify(teamInstanceRepository).removeUserFromTeamInstance(10L, 20L);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L)));
        }

        @Test
        void authorizationCheck_carriesTheRemovedUserAsTarget() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(teamWithRoster(game, 5L, 20L)));
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.REMOVE_USER, true));

            service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(5L));

            PermissionResource resource = captor.getValue().getResource();
            assertThat(captor.getValue().getResourceActions()).containsExactly(PlaygroundResourceAction.REMOVE_USER);
            assertThat(resource.getId()).isEqualTo("10");
            assertThat(stringAttribute(resource, "target_user_id")).isEqualTo("20");
            assertThat(stringListAttribute(resource, "team_member_ids")).containsExactlyInAnyOrder("5", "20");
        }

        @Test
        void denied_endsNoLivestream() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(5L)));
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void removeUserFromTeamInstance_readOnly_throws_noLivestreamEnded() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            assertReadOnly(() -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(20L)), 1L);
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void removeUserFromTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
        }
    }

    @Nested
    class RemoveHiddenUserFromTeamInstance {

        private static final String HANDLE = "hiddenUserHandle-0123x";
        private static final String NOT_FOUND_MESSAGE = "No one on this team matches that hidden player.";
        private static final Long GAME_ID = 1L;
        private static final Long OWNER_ID = 1L;
        private static final Long HIDDEN_ID = 20L;
        private static final Long STALE_ID = 30L;
        private static final PlaygroundPrincipal OWNER = TestConstants.principal(OWNER_ID);

        @Test
        void denied_neverMatchesAHandle() {
            Game game = createGame(GAME_ID, OWNER_ID);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThatThrownBy(() -> service.removeHiddenUserFromTeamInstance(10L, HANDLE, TestConstants.principal(5L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot REMOVE_USER on team-instance");
            verifyNoInteractions(hiddenUsers);
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
        }

        @Test
        void matchesAgainstTheLockedRoster_inOrder() {
            Game game = createGame(GAME_ID, OWNER_ID);
            stubFreshRoster(game, OWNER_ID, HIDDEN_ID);
            when(teamInstanceRepository.findWithLockById(10L))
                    .thenReturn(Optional.of(teamWithRoster(game, OWNER_ID, STALE_ID)));
            when(hiddenUsers.accountFor(HANDLE, GAME_ID, List.of(OWNER_ID, HIDDEN_ID), OWNER))
                    .thenReturn(Optional.of(HIDDEN_ID));

            service.removeHiddenUserFromTeamInstance(10L, HANDLE, OWNER);

            InOrder order = inOrder(permissionService, gameWriteGate, teamInstanceRepository, hiddenUsers);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(List.of(GAME_ID));
            order.verify(teamInstanceRepository).findWithLockById(10L);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(10L));
            order.verify(hiddenUsers).accountFor(HANDLE, GAME_ID, List.of(OWNER_ID, HIDDEN_ID), OWNER);
            order.verify(teamInstanceRepository).removeUserFromTeamInstance(10L, HIDDEN_ID);
        }

        @Test
        void noMatch_hiddenUserNotFound_fixedMessage_nothingRemoved() {
            Game game = createGame(GAME_ID, OWNER_ID);
            stubFreshRoster(game, OWNER_ID, HIDDEN_ID);
            when(hiddenUsers.accountFor(any(), any(), any(), any())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.removeHiddenUserFromTeamInstance(10L, HANDLE, OWNER))
                    .isInstanceOf(HiddenUserNotFoundException.class)
                    .hasMessage(NOT_FOUND_MESSAGE)
                    .hasNoCause();
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
            verifyNoInteractions(gameMediaService, gameEventPublisher);
        }

        @Test
        void match_sameStepsAsRemovalById() {
            Game game = createGame(GAME_ID, OWNER_ID);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setOrigin(GameOrigin.LOGGED);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            stubFreshRoster(game, OWNER_ID, HIDDEN_ID);
            when(recordedGamePlayers.accountsOn(GAME_ID)).thenReturn(Set.of(OWNER_ID, HIDDEN_ID), Set.of(OWNER_ID));
            when(hiddenUsers.accountFor(HANDLE, GAME_ID, List.of(OWNER_ID, HIDDEN_ID), OWNER))
                    .thenReturn(Optional.of(HIDDEN_ID));

            TeamInstance result = service.removeHiddenUserFromTeamInstance(10L, HANDLE, OWNER);

            assertThat(result.getId()).isEqualTo(10L);
            InOrder order = inOrder(recordedGamePlayers, teamInstanceRepository, gameMediaService);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamInstanceRepository).removeUserFromTeamInstance(10L, HIDDEN_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(HIDDEN_ID), OWNER_ID);
            order.verify(gameMediaService).endLivestreamByUserAndGame(HIDDEN_ID, GAME_ID);
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(event -> event instanceof TeamRosterUpdatedEvent updated
                            && updated.gameId().equals(GAME_ID)
                            && updated.teamInstanceId().equals(10L)));
        }

        @Test
        void authorizesWithNoTarget() {
            Game game = createGame(GAME_ID, OWNER_ID);
            stubFreshRoster(game, OWNER_ID, HIDDEN_ID);
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.REMOVE_USER, true));
            when(hiddenUsers.accountFor(HANDLE, GAME_ID, List.of(OWNER_ID, HIDDEN_ID), OWNER))
                    .thenReturn(Optional.of(HIDDEN_ID));

            service.removeHiddenUserFromTeamInstance(10L, HANDLE, OWNER);

            assertThat(captor.getAllValues()).hasSize(2).allSatisfy(check -> {
                assertThat(check.getResourceActions()).containsExactly(PlaygroundResourceAction.REMOVE_USER);
                assertThat(check.getResource().getId()).isEqualTo("10");
                assertThat(stringAttribute(check.getResource(), "target_user_id"))
                        .isNull();
            });
        }

        @Test
        void isTransactional() throws NoSuchMethodException {
            Transactional transactional = GameParticipantServiceImpl.class
                    .getMethod("removeHiddenUserFromTeamInstance", Long.class, String.class, PlaygroundPrincipal.class)
                    .getAnnotation(Transactional.class);

            assertThat(transactional).isNotNull();
            assertThat(transactional.readOnly()).isFalse();
        }

        private void stubFreshRoster(Game game, Long... rosterUserIds) {
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            List<TeamRosterRow> rows = new ArrayList<>();
            for (Long userId : rosterUserIds) {
                rows.add(new RosterRow(10L, game.getId(), userId));
            }
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(10L))).thenReturn(rows);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);
        }
    }

    @Nested
    class RemoveUsersFromTeamInstance {

        @Test
        void removeUsersFromTeamInstance_emptyInput_takesNoLock() {
            TeamInstance ti = createTeamInstance(10L, leagueGame(1L, 7L));
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));
            when(gameService.isReadable(ti.getGame(), principal)).thenReturn(true);

            assertThat(service.removeUsersFromTeamInstance(10L, Set.of(), principal))
                    .isSameAs(ti);
            verify(gameService).isReadable(ti.getGame(), principal);
            verifyNoInteractions(gameWriteGate, permissionService, gameEventPublisher);
            verify(teamInstanceRepository, never()).findWithLockById(any());
        }

        @Test
        void removeUsersFromTeamInstance_emptyInput_unreadableGame_isRefused_readsNoRoster() {
            Game privateGame = createGame(1L, 2L);
            privateGame.setVisibility(GameVisibility.PRIVATE);
            TeamInstance ti = spy(createTeamInstance(10L, privateGame));
            PlaygroundPrincipal principal = TestConstants.principal(3L);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));
            when(gameService.isReadable(ti.getGame(), principal)).thenReturn(false);

            assertThatThrownBy(() -> service.removeUsersFromTeamInstance(10L, Set.of(), principal))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot " + PlaygroundResourceAction.REMOVE_USER + " on team-instance");
            verifyNoInteractions(gameWriteGate, permissionService, gameEventPublisher, gameMediaService);
            verify(teamInstanceRepository, never()).findWithLockById(any());
            verify(ti, never()).getRoster();
            verify(ti, never()).getGuests();
        }

        @Test
        void removeUsersFromTeamInstance_readOnly_throws_noUserRemoved() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubBatchPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            assertReadOnly(
                    () -> service.removeUsersFromTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(1L)), 1L);
            verify(teamInstanceRepository, never()).removeUsersFromTeamInstance(any(), any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void removeUsersFromTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubReadOnlyTeamInstance(leagueGame(1L, 7L));
            stubBatchPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.removeUsersFromTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(3L)));
            verify(teamInstanceRepository, never()).removeUsersFromTeamInstance(any(), any());
        }

        @Test
        void checksOneResourcePerTarget_beforeAndAfterTheLock() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(10L)))
                    .thenReturn(List.of(new RosterRow(10L, 1L, 20L), new RosterRow(10L, 1L, 21L)));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(teamWithRoster(game, 20L, 21L)));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.REMOVE_USER, Set.of());

            service.removeUsersFromTeamInstance(10L, Set.of(20L, 21L), TestConstants.principal(1L));

            assertThat(checks).hasSize(4);
            assertThat(checks)
                    .extracting(check -> check.getResource().getId())
                    .containsExactly("10#0", "10#1", "10#0", "10#1");
            assertThat(checks)
                    .extracting(check -> stringAttribute(check.getResource(), "target_user_id"))
                    .containsExactlyInAnyOrder("20", "21", "20", "21");
            assertThat(checks).allSatisfy(check -> {
                assertThat(check.getResourceActions()).containsExactly(PlaygroundResourceAction.REMOVE_USER);
                assertThat(stringListAttribute(check.getResource(), "team_member_ids"))
                        .containsExactlyInAnyOrder("20", "21");
            });
            verify(permissionService, never())
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(teamInstanceRepository).removeUsersFromTeamInstance(10L, Set.of(20L, 21L));
        }

        @Test
        void oneTargetDenied_removesNothing_endsNoLivestream() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(teamWithRoster(game, 20L, 21L)));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.REMOVE_USER, Set.of("21"));
            Set<Long> targets = new LinkedHashSet<>(List.of(20L, 21L));

            assertThatThrownBy(() -> service.removeUsersFromTeamInstance(10L, targets, TestConstants.principal(20L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot REMOVE_USER on team-instance");
            assertThat(checks)
                    .extracting(check -> stringAttribute(check.getResource(), "target_user_id"))
                    .containsExactly("20", "21");
            verify(teamInstanceRepository, never()).removeUsersFromTeamInstance(any(), any());
            verifyNoInteractions(gameMediaService);
        }
    }

    @Nested
    class RosterActions {

        @Test
        void rosterAction_locksTheParentBeforeTheTeamInstance() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L));

            InOrder order = inOrder(teamInstanceRepository, gameWriteGate);
            order.verify(teamInstanceRepository).findGameIdById(10L);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(teamInstanceRepository).findWithLockById(10L);
        }

        @Test
        void rosterAction_unknownTeamInstance_throwsResourceNotFound_withoutLocking() {
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(99L))).thenReturn(List.of());
            when(teamInstanceRepository.findGameIdById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.removeUserFromTeamInstance(99L, 20L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .extracting(e -> ((ResourceNotFoundException) e).getResourceName())
                    .isEqualTo("team-instance");
            verifyNoInteractions(gameWriteGate);
            verify(teamInstanceRepository, never()).findWithLockById(any());
        }

        @Test
        void rosterAction_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            stubLockedTeamInstance(createGame(1L, 1L), new GameParentLock(Map.of(), Set.of()));
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            assertThatThrownBy(() -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyOnlyTheUnlockedCheck();
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
        }
    }

    @Nested
    class AuthorizeBeforeLock {

        private static final String BATCH_DELETE_PARTICIPANTS_DENIED =
                "User cannot delete all requested individual participants. Batch operations require authorization for every item.";
        private static final String BATCH_DELETE_TEAMS_DENIED =
                "User cannot delete all requested team instances. Batch operations require authorization for every item.";

        @Test
        void removeUserFromTeamInstance_checksTheScalarRowsBeforeAnyLock_thenAgainAfter() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(10L)))
                    .thenReturn(List.of(new RosterRow(10L, 1L, 5L), new RosterRow(10L, 1L, 20L)));
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.REMOVE_USER, true));

            service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(5L));

            InOrder order = inOrder(teamInstanceRepository, permissionService, gameWriteGate);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(10L));
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(teamInstanceRepository).findWithLockById(10L);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            PermissionResource unlocked = captor.getAllValues().getFirst().getResource();
            assertThat(unlocked.getId()).isEqualTo("10");
            assertThat(stringAttribute(unlocked, "target_user_id")).isEqualTo("20");
            assertThat(stringListAttribute(unlocked, "team_member_ids")).containsExactlyInAnyOrder("5", "20");
        }

        @Test
        void removeUserFromTeamInstance_unauthorized_sameMessage_noLockNoLoad() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_USER);

            assertThatThrownBy(() -> service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(5L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot REMOVE_USER on team-instance");
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(teamInstanceRepository, never()).findWithLockById(any());
            verify(teamInstanceRepository, never()).removeUserFromTeamInstance(any(), any());
        }

        @Test
        void removeUsersFromTeamInstance_oneTargetUnauthorized_refusedBeforeAnyLock() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.REMOVE_USER, Set.of("21"));
            Set<Long> targets = new LinkedHashSet<>(List.of(20L, 21L));

            assertThatThrownBy(() -> service.removeUsersFromTeamInstance(10L, targets, TestConstants.principal(20L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot REMOVE_USER on team-instance");
            assertThat(checks).hasSize(2);
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(teamInstanceRepository, never()).findWithLockById(any());
            verify(teamInstanceRepository, never()).removeUsersFromTeamInstance(any(), any());
        }

        @Test
        void removeUserFromTeamInstance_missingTeam_notFound_noCerbos() {
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(99L))).thenReturn(List.of());
            when(teamInstanceRepository.findGameIdById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.removeUserFromTeamInstance(99L, 20L, TestConstants.principal(5L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException("team-instance", "id", 99L).getMessage());
            verifyNoInteractions(permissionService, gameWriteGate);
        }

        @Test
        void deleteIndividualParticipant_unauthorized_sameMessage_noParentLockNoLoad() {
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> service.deleteIndividualParticipant(100L, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot DELETE on individual-participant");
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(individualParticipantRepository, never()).findWithLockById(any());
            verify(individualParticipantRepository, never()).delete(any());
        }

        @Test
        void deleteIndividualParticipant_missingId_emptyWithoutCerbosOrLock() {
            when(individualParticipantRepository.findAuthRowsByIdIn(List.of(999L)))
                    .thenReturn(List.of());
            when(individualParticipantRepository.findGameIdsByIdIn(List.of(999L)))
                    .thenReturn(Set.of());

            assertThat(service.deleteIndividualParticipant(999L, TestConstants.principal(1L)))
                    .isEmpty();
            verifyNoInteractions(permissionService, gameRepository);
            verify(gameWriteGate, never()).lockParentsOf(argThat(gameIds -> !gameIds.isEmpty()));
            verify(individualParticipantRepository, never()).delete(any());
        }

        @Test
        void deleteIndividualParticipants_oneUnauthorized_batchMessage_noLock() {
            stubOwnershipResolve(1L, 1L);
            stubOwnershipResolve(2L, 3L);
            when(individualParticipantRepository.findAuthRowsByIdIn(Set.of(100L, 200L)))
                    .thenReturn(List.of(new ParticipantRow(100L, 1L, 10L), new ParticipantRow(200L, 2L, 20L)));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.DELETE, "participant_user_id", Set.of("20"));

            assertThatThrownBy(
                            () -> service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage(BATCH_DELETE_PARTICIPANTS_DENIED);
            assertThat(checks)
                    .extracting(
                            check -> checkedEntityId(check),
                            check -> stringAttribute(check.getResource(), "participant_user_id"),
                            check -> stringAttribute(check.getResource(), "game_owner_id"))
                    .containsExactlyInAnyOrder(tuple("100", "10", "1"), tuple("200", "20", "3"));
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(individualParticipantRepository, never()).findWithGameByIdIn(any(), any(), any(), any());
            verify(individualParticipantRepository, never()).deleteAll(any());
        }

        @Test
        void deleteTeamInstance_unauthorized_sameMessage_noLock() {
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> service.deleteTeamInstance(10L, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("User cannot DELETE on team-instance");
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(teamInstanceRepository, never()).findWithLockById(any());
            verify(teamInstanceRepository, never()).deleteById(any());
        }

        @Test
        void deleteTeamInstances_oneUnauthorized_batchMessage_noLock() {
            stubOwnershipResolve(1L, 1L);
            stubOwnershipResolve(2L, 3L);
            when(teamInstanceRepository.findRosterRowsByIdIn(Set.of(10L, 20L)))
                    .thenReturn(List.of(new RosterRow(10L, 1L, null), new RosterRow(20L, 2L, null)));
            List<PermissionActionsOnResource> checks =
                    stubBatchPermissionCapturing(PlaygroundResourceAction.DELETE, "game_owner_id", Set.of("1"));

            assertThatThrownBy(() -> service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage(BATCH_DELETE_TEAMS_DENIED);
            assertThat(checks)
                    .extracting(
                            check -> checkedEntityId(check),
                            check -> stringAttribute(check.getResource(), "game_owner_id"))
                    .containsExactlyInAnyOrder(tuple("10", "1"), tuple("20", "3"));
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(teamInstanceRepository, never()).findWithGameAndRosterByIdInOrderByIdAsc(any());
            verify(teamInstanceRepository, never()).deleteAllById(any());
        }

        @Test
        void gameDeletedBeforeItsOwnerIsRead_isAsIfTheParticipantWereMissing() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            when(gameOwnershipResolver.resolve(1L))
                    .thenReturn(new GameOwnershipResolver.GameOwnership(null, List.of()));

            assertThat(service.deleteIndividualParticipant(100L, principal)).isEmpty();
            assertThat(service.deleteIndividualParticipants(Set.of(100L), principal))
                    .isEmpty();
            assertThat(service.deleteTeamInstance(10L, principal)).isEmpty();
            assertThat(service.deleteTeamInstances(Set.of(10L), principal)).isEmpty();
            assertMissing(() -> service.removeUserFromTeamInstance(10L, 20L, principal), "team-instance", 10L);
            assertMissing(() -> service.addGuestToTeamInstance(10L, "Dave", principal), "team-instance", 10L);
            assertMissing(
                    () -> service.updateIndividualParticipant(individualScoreRequest(100L), principal),
                    "individual-participant",
                    100L);
            assertMissing(
                    () -> service.updateIndividualParticipants(List.of(individualScoreRequest(100L)), principal),
                    "individual-participant",
                    100L);
            verifyNoInteractions(permissionService, gameWriteGate);
        }

        private void assertMissing(ThrowingCallable call, String resourceName, Long id) {
            assertThatThrownBy(call)
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException(resourceName, "id", id).getMessage());
        }

        @Test
        void addUserToTeamInstance_inTheService_isNotPreAuthorizedAgain() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);

            service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L));

            verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(teamInstanceRepository, never()).findRosterRowsByIdIn(anyCollection());
        }
    }

    @Nested
    class LockBeforeLoad {

        @Test
        void removeUserFromTeamInstance_locksTheGameBeforeTheTeam() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, teamInstanceRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
        }

        @Test
        void addUserToTeamInstance_locksTheGameBeforeTheTeam() {
            Game game = createGame(1L, 1L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.ADD_USER);
            when(playgroundUserRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);

            service.addUserToTeamInstance(10L, 20L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, teamInstanceRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
        }

        @Test
        void removeUserFromTeamInstance_groupGame_locksTheGameBeforeTheTeam() {
            Game game = createGame(1L, 1L);
            game.setGroupId(30L);
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);

            service.removeUserFromTeamInstance(10L, 20L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, teamInstanceRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
        }

        @Test
        void deleteIndividualParticipant_locksTheGameBeforeLoadingTheParticipant() {
            Game game = createGame(1L, 1L);
            when(individualParticipantRepository.findWithLockById(100L))
                    .thenReturn(Optional.of(createIndividualParticipant(100L, game, 10L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteIndividualParticipant(100L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, individualParticipantRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(individualParticipantRepository).findWithLockById(100L);
            verify(individualParticipantRepository).delete(any());
        }

        @Test
        void deleteIndividualParticipants_locksEveryGameInIdOrder_beforeLoading() {
            Game game1 = createGame(1L, 1L);
            Game leagueGame = leagueGame(2L, 7L);
            stubParticipantsOn(leagueGame, game1);
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1, leagueGame));

            service.deleteIndividualParticipants(Set.of(100L, 200L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, individualParticipantRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L));
            order.verify(individualParticipantRepository)
                    .findWithGameByIdIn(eq(Set.of(100L, 200L)), any(), any(), any());
            verify(gameRepository, never()).findWithLockById(any());
        }

        @Test
        void deleteTeamInstance_locksTheGameBeforeLoadingTheTeam() {
            Game game = createGame(1L, 1L);
            when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(createTeamInstance(10L, game)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstance(10L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, teamInstanceRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockById(10L);
            verify(teamInstanceRepository).deleteById(10L);
        }

        @Test
        void deleteTeamInstances_locksEveryGameInIdOrder_beforeLoading() {
            Game game1 = createGame(1L, 1L);
            Game game2 = createGame(2L, 1L);
            Game leagueGame = leagueGame(3L, 7L);
            Set<Long> teamIds = Set.of(10L, 20L, 30L);
            when(teamInstanceRepository.findRosterRowsByIdIn(teamIds))
                    .thenReturn(List.of(
                            new RosterRow(10L, 2L, null), new RosterRow(20L, 1L, null), new RosterRow(30L, 3L, null)));
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L, 3L)))
                    .thenReturn(parentLock(Set.of(), game1, game2, leagueGame));
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(teamIds))
                    .thenReturn(List.of(
                            createTeamInstance(10L, game2),
                            createTeamInstance(20L, game1),
                            createTeamInstance(30L, leagueGame)));
            for (Long gameId : List.of(1L, 2L, 3L)) {
                stubOwnershipResolve(gameId, 1L);
            }
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstances(teamIds, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, teamInstanceRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L, 3L));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L, 3L));
            order.verify(teamInstanceRepository).findWithGameAndRosterByIdInOrderByIdAsc(teamIds);
            verify(gameRepository, never()).findWithLockById(any());
            verify(teamInstanceRepository).deleteAllById(teamIds);
        }

        @Test
        void deleteIndividualParticipants_rowInsertedAfterThePreCheck_isNeitherLockedNorDeleted() {
            Game checkedGame = createGame(1L, 1L);
            Game strangersGame = createGame(2L, 9L);
            Set<Long> ids = Set.of(100L, 200L);
            IndividualParticipant checked = createIndividualParticipant(100L, checkedGame, 10L);
            when(individualParticipantRepository.findAuthRowsByIdIn(ids))
                    .thenReturn(List.of(new ParticipantRow(100L, 1L, 10L)));
            when(individualParticipantRepository.findGameIdsByIdIn(ids)).thenReturn(Set.of(1L, 2L));
            when(individualParticipantRepository.findWithGameByIdIn(eq(ids), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(checked, createIndividualParticipant(200L, strangersGame, 20L)),
                            p -> ScrollPosition.offset()));
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(checked), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, 1L);
            stubOwnershipResolve(2L, 9L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<IndividualParticipant> deleted =
                    service.deleteIndividualParticipants(ids, TestConstants.principal(1L));

            verify(gameWriteGate).lockParentsOf(Set.of(1L));
            verify(gameWriteGate, never()).lockParentsOf(argThat(gameIds -> gameIds.contains(2L)));
            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findWithLockById(2L);
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            assertThat(deleted).containsExactly(checked);
            verify(individualParticipantRepository).deleteAll(List.of(checked));
        }

        @Test
        void deleteTeamInstances_rowInsertedAfterThePreCheck_isNeitherLockedNorDeleted() {
            Game checkedGame = createGame(1L, 1L);
            Game strangersGame = createGame(2L, 9L);
            Set<Long> ids = Set.of(10L, 20L);
            TeamInstance checked = createTeamInstance(10L, checkedGame);
            when(teamInstanceRepository.findRosterRowsByIdIn(ids)).thenReturn(List.of(new RosterRow(10L, 1L, null)));
            when(teamInstanceRepository.findGameIdsByIdIn(ids)).thenReturn(Set.of(1L, 2L));
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(ids))
                    .thenReturn(List.of(checked, createTeamInstance(20L, strangersGame)));
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L)))
                    .thenReturn(List.of(checked));
            stubOwnershipResolve(1L, 1L);
            stubOwnershipResolve(2L, 9L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<TeamInstance> deleted = service.deleteTeamInstances(ids, TestConstants.principal(1L));

            verify(gameWriteGate).lockParentsOf(Set.of(1L));
            verify(gameWriteGate, never()).lockParentsOf(argThat(gameIds -> gameIds.contains(2L)));
            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findWithLockById(2L);
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            assertThat(deleted).containsExactly(checked);
            verify(teamInstanceRepository).deleteAllById(Set.of(10L));
        }

        private void stubParticipantsOn(Game gameOf100, Game gameOf200) {
            Set<Long> ids = Set.of(100L, 200L);
            when(individualParticipantRepository.findAuthRowsByIdIn(ids))
                    .thenReturn(List.of(
                            new ParticipantRow(100L, gameOf100.getId(), 10L),
                            new ParticipantRow(200L, gameOf200.getId(), 20L)));
            when(individualParticipantRepository.findWithGameByIdIn(eq(ids), any(), any(), any()))
                    .thenReturn(Window.from(
                            List.of(
                                    createIndividualParticipant(100L, gameOf100, 10L),
                                    createIndividualParticipant(200L, gameOf200, 20L)),
                            p -> ScrollPosition.offset()));
            stubOwnershipResolve(gameOf100.getId(), 1L);
            stubOwnershipResolve(gameOf200.getId(), 1L);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);
        }
    }

    @Nested
    class RecordedRemoval {

        private static final Long GAME_ID = 1L;
        private static final Long OWNER_ID = 1L;
        private static final Long PLAYER_ID = 9L;
        private static final Long OTHER_ID = 5L;

        @Test
        void removeUserFromTeamInstance_self_callsLeftWithTheCaller() {
            Game game = recordedGame(GAME_ID);
            stubTeamForRemoval(game, PLAYER_ID);
            stubAccountsOn(Set.of(PLAYER_ID), Set.of());

            service.removeUserFromTeamInstance(10L, PLAYER_ID, TestConstants.principal(PLAYER_ID));

            InOrder order = inOrder(recordedGamePlayers, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamInstanceRepository).removeUserFromTeamInstance(10L, PLAYER_ID);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), PLAYER_ID);
        }

        @Test
        void removeUserFromTeamInstance_ownerRemovesAnother_leftWithoutTheCaller() {
            Game game = recordedGame(GAME_ID);
            stubTeamForRemoval(game, OWNER_ID, PLAYER_ID);
            stubAccountsOn(Set.of(OWNER_ID, PLAYER_ID), Set.of(OWNER_ID));

            service.removeUserFromTeamInstance(10L, PLAYER_ID, TestConstants.principal(OWNER_ID));

            verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), OWNER_ID);
        }

        @Test
        void removeUserFromTeamInstance_notOnTheTeam_leftNotCalled() {
            stubTeamForRemoval(recordedGame(GAME_ID), OWNER_ID);
            stubAccountsOn(Set.of(OWNER_ID), Set.of(OWNER_ID));

            service.removeUserFromTeamInstance(10L, PLAYER_ID, TestConstants.principal(OWNER_ID));

            verify(recordedGamePlayers, times(2)).accountsOn(GAME_ID);
            verify(recordedGamePlayers, never()).left(any(), any(), any());
        }

        @Test
        void removeUserFromTeamInstance_plannedGame_neitherReadNorLeft() {
            stubTeamForRemoval(createGame(GAME_ID, OWNER_ID), PLAYER_ID);

            service.removeUserFromTeamInstance(10L, PLAYER_ID, TestConstants.principal(PLAYER_ID));

            verify(teamInstanceRepository).removeUserFromTeamInstance(10L, PLAYER_ID);
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void updateTeamInstance_rosterReplacement_droppedAccountsLeave() {
            Game game = recordedGame(GAME_ID);
            stubUpdatedTeam(game, OTHER_ID, PLAYER_ID);
            stubAccountsOn(Set.of(OTHER_ID, PLAYER_ID), Set.of(OTHER_ID));

            service.updateTeamInstance(rosterRequest(10L, Set.of(OTHER_ID)), TestConstants.principal(OWNER_ID));

            InOrder order = inOrder(recordedGamePlayers, playgroundUserRepository, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(playgroundUserRepository).getReferenceById(OTHER_ID);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), OWNER_ID);
        }

        @Test
        void updateTeamInstance_scoreOnly_onARecordedGame_readsNothing() {
            stubUpdatedTeam(recordedGame(GAME_ID), PLAYER_ID);

            service.updateTeamInstance(teamScoreRequest(10L), TestConstants.principal(OWNER_ID));

            verify(participantMetadataService).updateTeamMetadata(eq(10L), any(), any());
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void updateTeamInstance_userIdsExplicitNull_onARecordedGame_everyoneLeaves() {
            Game game = recordedGame(GAME_ID);
            stubUpdatedTeam(game, OTHER_ID, PLAYER_ID);
            stubAccountsOn(Set.of(OTHER_ID, PLAYER_ID), Set.of());

            service.updateTeamInstance(rosterRequest(10L, null), TestConstants.principal(PLAYER_ID));

            verify(recordedGamePlayers).left(game, Set.of(OTHER_ID, PLAYER_ID), PLAYER_ID);
        }

        @Test
        void updateTeamInstances_oneRequestExplicitNull_otherOmitted_readsThatGameOnly() {
            Game game1 = recordedGame(1L);
            Game game2 = recordedGame(2L);
            stubUpdatedTeams(List.of(game1, game2), teamWithRoster(game1, PLAYER_ID), teamOf(20L, game2, OTHER_ID));
            when(recordedGamePlayers.accountsOn(1L)).thenReturn(Set.of(PLAYER_ID), Set.of());

            service.updateTeamInstances(
                    List.of(rosterRequest(10L, null), teamRenameRequest(20L)), TestConstants.principal(OWNER_ID));

            verify(recordedGamePlayers, times(2)).accountsOn(1L);
            verify(recordedGamePlayers, never()).accountsOn(2L);
            verify(recordedGamePlayers).left(game1, Set.of(PLAYER_ID), OWNER_ID);
        }

        @Test
        void updateTeamInstances_recorded_moveBetweenTeams_isNotALeave() {
            Game game = recordedGame(GAME_ID);
            TeamInstance teamA = teamWithRoster(game, PLAYER_ID);
            TeamInstance teamB = teamOf(20L, game);
            stubUpdatedTeams(List.of(game), teamA, teamB);
            stubAccountsOnTheRostersOf(teamA, teamB);

            service.updateTeamInstances(
                    List.of(rosterRequest(10L, Set.of()), rosterRequest(20L, Set.of(PLAYER_ID))),
                    TestConstants.principal(OWNER_ID));

            assertThat(teamB.getRoster()).extracting(PlaygroundUser::getId).containsExactly(PLAYER_ID);
            verify(recordedGamePlayers, never()).left(any(), any(), any());
            verify(recordedGamePlayers, times(2)).accountsOn(GAME_ID);
        }

        @Test
        void updateTeamInstances_removeThenAddSameAccountInOneBatch_leftNotCalled() {
            Game game = recordedGame(GAME_ID);
            TeamInstance teamA = spy(teamWithRoster(game, PLAYER_ID));
            TeamInstance teamB = spy(teamOf(20L, game));
            stubUpdatedTeams(List.of(game), teamA, teamB);
            stubAccountsOnTheRostersOf(teamA, teamB);

            service.updateTeamInstances(
                    List.of(rosterRequest(10L, Set.of()), rosterRequest(20L, Set.of(PLAYER_ID))),
                    TestConstants.principal(OWNER_ID));

            InOrder order = inOrder(recordedGamePlayers, teamA, teamB, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamA).setRoster(any());
            order.verify(teamB).setRoster(any());
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            verify(recordedGamePlayers, times(2)).accountsOn(GAME_ID);
            verify(recordedGamePlayers, never()).left(any(), any(), any());
        }

        @Test
        void deleteTeamInstance_wholeRosterLeaves() {
            Game game = recordedGame(GAME_ID);
            when(teamInstanceRepository.findWithLockById(10L))
                    .thenReturn(Optional.of(teamWithRoster(game, OTHER_ID, PLAYER_ID)));
            stubOwnershipResolve(GAME_ID, OWNER_ID);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);
            stubAccountsOn(Set.of(OTHER_ID, PLAYER_ID), Set.of());

            service.deleteTeamInstance(10L, TestConstants.principal(OWNER_ID));

            InOrder order = inOrder(recordedGamePlayers, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamInstanceRepository).deleteById(10L);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(OTHER_ID, PLAYER_ID), OWNER_ID);
        }

        @Test
        void deleteIndividualParticipant_recordedSingles_self_vacates_keepsTheRowAndItsId() {
            Game game = recordedSingles();
            IndividualParticipant participant = stubSinglesRow(game, PLAYER_ID);
            stubAccountsOn(Set.of(PLAYER_ID), Set.of());

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(100L, TestConstants.principal(PLAYER_ID));

            assertThat(result).containsSame(participant);
            assertThat(participant.getId()).isEqualTo(100L);
            assertThat(participant.getUserId()).isNull();
            assertThat(participant.getVacatedAt()).isNotNull();
            verify(individualParticipantRepository).save(participant);
            verify(individualParticipantRepository, never()).delete(any());
            verify(gameMediaService).endLivestreamByUserAndGame(PLAYER_ID, GAME_ID);
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(event -> event instanceof GameParticipantRemovedEvent removed
                            && removed.gameId().equals(GAME_ID)
                            && removed.participantId().equals(100L)));
            InOrder order = inOrder(recordedGamePlayers, individualParticipantRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(individualParticipantRepository).save(participant);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), PLAYER_ID);
        }

        @Test
        void deleteIndividualParticipant_recordedSingles_ownerRemovesAnother_deletesTheRow() {
            Game game = recordedSingles();
            IndividualParticipant participant = stubSinglesRow(game, PLAYER_ID);
            stubAccountsOn(Set.of(PLAYER_ID), Set.of());

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(100L, TestConstants.principal(OWNER_ID));

            assertThat(result).containsSame(participant);
            assertThat(participant.getUserId()).isEqualTo(PLAYER_ID);
            assertThat(participant.getVacatedAt()).isNull();
            verify(individualParticipantRepository).delete(participant);
            verify(individualParticipantRepository, never()).save(any());
            verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), OWNER_ID);
        }

        @Test
        void deleteIndividualParticipant_vacatedRow_byTheOwner_deletesIt_leftNotCalled() {
            IndividualParticipant participant = stubSinglesRow(recordedSingles(), null);
            participant.setVacatedAt(Instant.parse("2025-06-02T09:00:00Z"));
            stubAccountsOn(Set.of(OTHER_ID), Set.of(OTHER_ID));

            service.deleteIndividualParticipant(100L, TestConstants.principal(OWNER_ID));

            verify(individualParticipantRepository).delete(participant);
            verify(individualParticipantRepository, never()).save(any());
            verify(recordedGamePlayers, never()).left(any(), any(), any());
            verifyNoInteractions(gameMediaService);
        }

        @Test
        void deleteIndividualParticipants_recorded_selfAndAnother_vacatesOneDeletesOne() {
            Game game = recordedSingles();
            IndividualParticipant own = createIndividualParticipant(100L, game, OWNER_ID);
            IndividualParticipant other = createIndividualParticipant(101L, game, OTHER_ID);
            when(individualParticipantRepository.findWithGameByIdIn(eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(own, other), p -> ScrollPosition.offset()));
            stubOwnershipResolve(GAME_ID, OWNER_ID);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);
            stubAccountsOn(Set.of(OWNER_ID, OTHER_ID), Set.of());

            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(100L, 101L), TestConstants.principal(OWNER_ID));

            assertThat(result).containsExactlyInAnyOrder(own, other);
            assertThat(own.getUserId()).isNull();
            assertThat(own.getVacatedAt()).isNotNull();
            assertThat(other.getUserId()).isEqualTo(OTHER_ID);
            verify(individualParticipantRepository).save(own);
            verify(individualParticipantRepository).deleteAll(List.of(other));
            verify(gameMediaService).endLivestreamByUserAndGame(OWNER_ID, GAME_ID);
            verify(gameMediaService).endLivestreamByUserAndGame(OTHER_ID, GAME_ID);
            InOrder order = inOrder(recordedGamePlayers, individualParticipantRepository, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(individualParticipantRepository).save(own);
            order.verify(individualParticipantRepository).deleteAll(List.of(other));
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(OWNER_ID, OTHER_ID), OWNER_ID);
        }

        @Test
        void deleteTeamInstances_recorded_bothRostersLeave() {
            Game game = recordedGame(GAME_ID);
            when(teamInstanceRepository.findWithGameAndRosterByIdInOrderByIdAsc(Set.of(10L, 20L)))
                    .thenReturn(List.of(teamOf(10L, game, PLAYER_ID), teamOf(20L, game, OTHER_ID)));
            stubOwnershipResolve(GAME_ID, OWNER_ID);
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);
            stubAccountsOn(Set.of(PLAYER_ID, OTHER_ID), Set.of());

            service.deleteTeamInstances(Set.of(10L, 20L), TestConstants.principal(OWNER_ID));

            InOrder order = inOrder(recordedGamePlayers, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamInstanceRepository).deleteAllById(Set.of(10L, 20L));
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID, OTHER_ID), OWNER_ID);
        }

        @Test
        void removeUsersFromTeamInstance_selfAndAnother_bothLeave() {
            Game game = recordedGame(GAME_ID);
            stubTeamForRemoval(game, OWNER_ID, PLAYER_ID);
            stubBatchPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);
            stubAccountsOn(Set.of(OWNER_ID, PLAYER_ID), Set.of());

            service.removeUsersFromTeamInstance(10L, Set.of(OWNER_ID, PLAYER_ID), TestConstants.principal(OWNER_ID));

            InOrder order = inOrder(recordedGamePlayers, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(teamInstanceRepository).removeUsersFromTeamInstance(10L, Set.of(OWNER_ID, PLAYER_ID));
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(OWNER_ID, PLAYER_ID), OWNER_ID);
        }

        @Test
        void deleteIndividualParticipant_plannedSingles_self_deletesAsToday() {
            Game game = createGame(GAME_ID, OWNER_ID);
            game.setSportType(SportType.TENNIS);
            IndividualParticipant participant = stubSinglesRow(game, PLAYER_ID);

            service.deleteIndividualParticipant(100L, TestConstants.principal(PLAYER_ID));

            assertThat(participant.getUserId()).isEqualTo(PLAYER_ID);
            verify(individualParticipantRepository).delete(participant);
            verify(individualParticipantRepository, never()).save(any());
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void left_runsAfterTheGameLock() {
            Game game = recordedGame(GAME_ID);
            stubTeamForRemoval(game, PLAYER_ID);
            stubAccountsOn(Set.of(PLAYER_ID), Set.of());

            service.removeUserFromTeamInstance(10L, PLAYER_ID, TestConstants.principal(PLAYER_ID));

            InOrder order = inOrder(gameRepository, recordedGamePlayers);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(recordedGamePlayers, times(2)).accountsOn(GAME_ID);
            order.verify(recordedGamePlayers).left(game, Set.of(PLAYER_ID), PLAYER_ID);
        }

        private Game recordedGame(Long id) {
            Game game = createGame(id, OWNER_ID);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setVisibility(GameVisibility.PRIVATE);
            game.setOrigin(GameOrigin.LOGGED);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            return game;
        }

        private Game recordedSingles() {
            Game game = recordedGame(GAME_ID);
            game.setSportType(SportType.TENNIS);
            return game;
        }

        private void stubAccountsOn(Set<Long> before, Set<Long> after) {
            when(recordedGamePlayers.accountsOn(GAME_ID)).thenReturn(before, after);
        }

        private void stubAccountsOnTheRostersOf(TeamInstance... teams) {
            when(recordedGamePlayers.accountsOn(GAME_ID)).thenAnswer(inv -> {
                Set<Long> accounts = new HashSet<>();
                for (TeamInstance team : teams) {
                    team.getRoster().forEach(user -> accounts.add(user.getId()));
                }
                return accounts;
            });
        }

        private void stubTeamForRemoval(Game game, Long... rosterUserIds) {
            stubLockedTeamInstance(game, parentLock(Set.of(), game));
            when(teamInstanceRepository.findWithLockById(10L))
                    .thenReturn(Optional.of(teamWithRoster(game, rosterUserIds)));
            stubOwnershipResolve(game.getId(), OWNER_ID);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_USER);
        }

        private void stubUpdatedTeam(Game game, Long... rosterUserIds) {
            when(gameRepository.findWithLockById(game.getId())).thenReturn(Optional.of(game));
            when(teamInstanceRepository.findWithLockById(10L))
                    .thenReturn(Optional.of(teamWithRoster(game, rosterUserIds)));
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.getReferenceById(any())).thenAnswer(inv -> createUser(inv.getArgument(0)));
            stubOwnershipResolve(game.getId(), OWNER_ID);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
        }

        private void stubUpdatedTeams(List<Game> games, TeamInstance... teams) {
            Set<Long> teamIds = new HashSet<>();
            for (TeamInstance team : teams) {
                teamIds.add(team.getId());
            }
            Set<Long> gameIds = new HashSet<>();
            for (Game game : games) {
                gameIds.add(game.getId());
                stubOwnershipResolve(game.getId(), OWNER_ID);
            }
            when(teamInstanceRepository.findGameIdsByIdIn(teamIds)).thenReturn(gameIds);
            when(gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)).thenReturn(games);
            when(teamInstanceRepository.findWithGameByIdIn(eq(teamIds), any(), any(), any()))
                    .thenReturn(Window.from(List.of(teams), p -> ScrollPosition.offset()));
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));
            when(playgroundUserRepository.getReferenceById(any())).thenAnswer(inv -> createUser(inv.getArgument(0)));
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
        }

        private TeamInstance teamOf(Long id, Game game, Long... rosterUserIds) {
            TeamInstance team = createTeamInstance(id, game);
            for (Long userId : rosterUserIds) {
                team.getRoster().add(createUser(userId));
            }
            return team;
        }

        private IndividualParticipant stubSinglesRow(Game game, Long userId) {
            IndividualParticipant participant = createIndividualParticipant(100L, game, userId);
            when(individualParticipantRepository.findWithLockById(100L)).thenReturn(Optional.of(participant));
            when(individualParticipantRepository.save(participant)).thenReturn(participant);
            stubOwnershipResolve(GAME_ID, OWNER_ID);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);
            return participant;
        }

        private UpdateTeamInstanceRequest rosterRequest(Long id, Set<Long> userIds) {
            UpdateTeamInstanceRequest request = omittedTeamInstanceRequest(id);
            request.setUserIds(ArgumentValue.ofNullable(userIds));
            return request;
        }
    }

    @Nested
    class SelfRemovedUserIds {

        @Test
        void getSelfRemovedUserIds_asksForTheViewer_orNobodyWithoutAPrincipal() {
            when(recordedGamePlayers.selfRemovedVisibleTo(Set.of(4L), 3L)).thenReturn(Map.of(4L, List.of(9L)));

            assertThat(service.getSelfRemovedUserIds(Set.of(4L), TestConstants.principal(3L)))
                    .isEqualTo(Map.of(4L, List.of(9L)));
            service.getSelfRemovedUserIds(Set.of(4L), null);

            verify(recordedGamePlayers).selfRemovedVisibleTo(Set.of(4L), null);
        }
    }

    private void verifyOneRemovalEventEach(Long... participantIds) {
        for (Long participantId : participantIds) {
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(event -> event instanceof GameParticipantRemovedEvent removed
                            && removed.participantId().equals(participantId)));
        }
        verifyNoMoreInteractions(gameEventPublisher);
    }

    private Game createGame(Long id, Long createdBy) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private PlaygroundUser createUser(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        return user;
    }

    private TeamInstance createTeamInstance(Long id, Game game) {
        TeamInstance ti = new TeamInstance();
        ti.setId(id);
        ti.setGame(game);
        ti.setName("Team " + id);
        ti.setRoster(new HashSet<>());
        return ti;
    }

    private TeamInstance teamWithRoster(Game game, Long... userIds) {
        TeamInstance ti = createTeamInstance(10L, game);
        for (Long userId : userIds) {
            ti.getRoster().add(createUser(userId));
        }
        return ti;
    }

    private IndividualParticipant createIndividualParticipant(Long id, Game game, Long userId) {
        IndividualParticipant ip = new IndividualParticipant();
        ip.setId(id);
        ip.setGame(game);
        ip.setUserId(userId);
        return ip;
    }

    private void stubOwnershipResolve(Long gameId, Long ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubBatchGameLock(Set<Long> teamInstanceIds, Game game) {
        when(teamInstanceRepository.findGameIdsByIdIn(teamInstanceIds)).thenReturn(Set.of(game.getId()));
        when(gameWriteGate.lockParentsOf(Set.of(game.getId()))).thenReturn(parentLock(Set.of(), game));
        when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(game.getId())))
                .thenReturn(List.of(game));
    }

    private void stubLockedTeamInstance(Game game, GameParentLock parentLock) {
        TeamInstance ti = createTeamInstance(10L, game);
        when(teamInstanceRepository.findGameIdById(10L)).thenReturn(Optional.of(game.getId()));
        when(gameWriteGate.lockParentsOf(List.of(game.getId()))).thenReturn(parentLock);
        when(teamInstanceRepository.findWithLockById(10L)).thenReturn(Optional.of(ti));
        when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));
        stubOwnershipResolve(game.getId(), 1L);
    }

    private void stubReadOnlyTeamInstance(Game game) {
        stubLockedTeamInstance(game, parentLock(Set.of(game.getId()), game));
    }

    private void stubTeamGame(Game game, GameParentLock parentLock) {
        when(gameWriteGate.lockParentsOf(List.of(game.getId()))).thenReturn(parentLock);
        when(gameRepository.findById(game.getId())).thenReturn(Optional.of(game));
        BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
        basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
        stubOwnershipResolve(game.getId(), 1L);
    }

    private static CreateTeamInstanceRequest teamRequest(Long gameId, String name) {
        CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
        request.setGameId(gameId);
        request.setName(name);
        return request;
    }

    private Game leagueGame(Long id, Long leagueId) {
        Game game = createGame(id, 1L);
        game.setLeagueId(leagueId);
        return game;
    }

    private static UpdateTeamInstanceRequest omittedTeamInstanceRequest(Long id) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(id);
        request.setName(ArgumentValue.omitted());
        request.setDescription(ArgumentValue.omitted());
        request.setUserIds(ArgumentValue.omitted());
        request.setMetadata(ArgumentValue.omitted());
        return request;
    }

    private static UpdateTeamInstanceRequest teamScoreRequest(Long id) {
        UpdateTeamInstanceRequest request = omittedTeamInstanceRequest(id);
        request.setMetadata(ArgumentValue.ofNullable(basketballScore(5)));
        return request;
    }

    private static UpdateTeamInstanceRequest teamRenameRequest(Long id) {
        UpdateTeamInstanceRequest request = omittedTeamInstanceRequest(id);
        request.setName(ArgumentValue.ofNullable("Renamed"));
        return request;
    }

    private static UpdateIndividualParticipantRequest individualScoreRequest(Long id) {
        UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
        request.setId(id);
        request.setMetadata(ArgumentValue.ofNullable(basketballScore(5)));
        return request;
    }

    private static ParticipantMetadataInputGraphQLDto basketballScore(int score) {
        return new ParticipantMetadataInputGraphQLDto(
                null, new BasketballParticipantMetadataInputGraphQLDto(score), null, null, null, null);
    }

    private static String stringAttribute(PermissionResource resource, String name) {
        PermissionAttribute attribute = resource.getAttributes().get(name);
        return attribute == null
                ? null
                : attribute.getAttributeValue().toValue().getStringValue();
    }

    private static List<String> stringListAttribute(PermissionResource resource, String name) {
        return resource.getAttributes().get(name).getAttributeValue().toValue().getListValue().getValuesList().stream()
                .map(value -> value.getStringValue())
                .toList();
    }

    private List<PermissionActionsOnResource> stubBatchPermissionCapturing(
            PlaygroundResourceAction action, Set<String> deniedTargets) {
        return stubBatchPermissionCapturing(action, "target_user_id", deniedTargets);
    }

    private List<PermissionActionsOnResource> stubBatchPermissionCapturing(
            PlaygroundResourceAction action, String deniedAttribute, Set<String> deniedValues) {
        List<PermissionActionsOnResource> captured = new ArrayList<>();
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> checks = invocation.getArgument(1);
                    captured.addAll(checks);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource check : checks) {
                        String value = stringAttribute(check.getResource(), deniedAttribute);
                        result.put(check.getResource(), Map.of(action, !deniedValues.contains(value)));
                    }
                    return result;
                });
        return captured;
    }

    private static List<TeamRosterRow> emptyTeamRows(Long gameId, Collection<Long> teamInstanceIds) {
        return teamInstanceIds.stream()
                .map(id -> (TeamRosterRow) new RosterRow(id, gameId, null))
                .toList();
    }

    private static List<ParticipantAuthRow> participantRows(Long gameId, Long userId, Collection<Long> ids) {
        return ids.stream()
                .map(id -> (ParticipantAuthRow) new ParticipantRow(id, gameId, userId))
                .toList();
    }

    private static List<GameAuthRow> authRows(Collection<Long> gameIds) {
        return gameIds.stream()
                .map(id -> (GameAuthRow) new AuthRow(id, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null))
                .toList();
    }

    private record RosterRow(Long getTeamInstanceId, Long getGameId, Long getUserId) implements TeamRosterRow {}

    private record ParticipantRow(Long getId, Long getGameId, Long getUserId) implements ParticipantAuthRow {}

    private record AuthRow(
            Long getId,
            GameStatus getGameStatus,
            GameVisibility getVisibility,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt)
            implements GameAuthRow {}

    private static void assertReadOnly(ThrowingCallable call, Long gameId) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(gameId);
    }

    private static String checkedEntityId(PermissionActionsOnResource check) {
        return check.getResource().getId().split("#")[0];
    }

    private void verifyOnlyTheUnlockedCheck() {
        verify(permissionService).hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
        verify(permissionService, never()).hasPermission(any(PermissionPrincipal.class), anyList());
    }

    private void verifyOnlyTheUnlockedBatchCheck() {
        verify(permissionService).hasPermission(any(PermissionPrincipal.class), anyList());
        verify(permissionService, never())
                .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, true));
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, false));
    }

    private void stubBatchPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> checks = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource check : checks) {
                        result.put(check.getResource(), Map.of(action, true));
                    }
                    return result;
                });
    }

    private void stubBatchPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> checks = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource check : checks) {
                        result.put(check.getResource(), Map.of(action, false));
                    }
                    return result;
                });
    }
}
