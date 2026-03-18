package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.BasketballFormat;
import com.wilton.playground.core.domain.BasketballGameMetadata;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TennisFormat;
import com.wilton.playground.core.domain.TennisGameMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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
    private PlayerRepository playerRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private ParticipantMetadataService participantMetadataService;

    @Mock
    private LivestreamService livestreamService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameParticipantServiceImpl(
                teamInstanceRepository,
                individualParticipantRepository,
                gameRepository,
                playerRepository,
                permissionService,
                gameMetadataService,
                participantMetadataService,
                livestreamService,
                gameOwnershipResolver,
                gameEventPublisher,
                gameInviteeResolver);
        TransactionSynchronizationManager.initSynchronization();
        // Default stub: invitee resolvers return empty lists for any game
        when(gameInviteeResolver.resolvePendingInviteeUserIds(any())).thenReturn(List.of());
        when(gameInviteeResolver.resolveAcceptedInviteeUserIds(any())).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Nested
    class ArePlayersInGame {

        @Test
        void teamSport_returnsPlayersFoundInTeamTable() {
            when(teamInstanceRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of(10L));
            when(individualParticipantRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of());

            Map<Long, Boolean> result = service.arePlayersInGame(Set.of(10L, 11L), 1L, createPrincipal("user1"));

            assertTrue(result.get(10L));
            org.junit.jupiter.api.Assertions.assertFalse(result.get(11L));
        }

        @Test
        void individualSport_returnsPlayersFoundInIndividualTable() {
            when(teamInstanceRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of());
            when(individualParticipantRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L)))
                    .thenReturn(Set.of(11L));

            Map<Long, Boolean> result = service.arePlayersInGame(Set.of(10L, 11L), 1L, createPrincipal("user1"));

            org.junit.jupiter.api.Assertions.assertFalse(result.get(10L));
            assertTrue(result.get(11L));
        }

        @Test
        void unionsResultsFromBothTables() {
            when(teamInstanceRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L, 12L)))
                    .thenReturn(Set.of(10L));
            when(individualParticipantRepository.findPlayerIdsInGame(1L, Set.of(10L, 11L, 12L)))
                    .thenReturn(Set.of(11L));

            Map<Long, Boolean> result = service.arePlayersInGame(Set.of(10L, 11L, 12L), 1L, createPrincipal("user1"));

            assertTrue(result.get(10L));
            assertTrue(result.get(11L));
            org.junit.jupiter.api.Assertions.assertFalse(result.get(12L));
        }
    }

    @Nested
    class CreateIndividualParticipant {

        @Test
        void createsParticipant() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playerRepository.findWithUserById(10L)).thenReturn(Optional.of(player));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(individualParticipantRepository.save(any(IndividualParticipant.class)))
                    .thenAnswer(inv -> {
                        IndividualParticipant ip = inv.getArgument(0);
                        ip.setId(100L);
                        return ip;
                    });

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setPlayerId(10L);

            IndividualParticipant result = service.createIndividualParticipant(request, createPrincipal("user1"));

            assertNotNull(result);
            assertEquals(game, result.getGame());
            assertEquals(player, result.getPlayer());
            verify(participantMetadataService).createIndividualMetadata(result);
        }

        @Test
        void authorizationCheck_passesIndividualParticipantEnricher() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playerRepository.findWithUserById(10L)).thenReturn(Optional.of(player));
            stubOwnershipResolve(1L, "organizer1");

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
            request.setPlayerId(10L);

            service.createIndividualParticipant(request, createPrincipal("user1"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
            assertTrue(attrs.containsKey("participant_user_id"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playerRepository.findWithUserById(10L)).thenReturn(Optional.of(player));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setPlayerId(10L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createIndividualParticipant(request, createPrincipal("user1")));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(999L);
            request.setPlayerId(10L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.createIndividualParticipant(request, createPrincipal("user1")));
        }

        @Test
        void playerNotFound_throwsResourceNotFound() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.SINGLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(playerRepository.findWithUserById(999L)).thenReturn(Optional.empty());

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setPlayerId(999L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.createIndividualParticipant(request, createPrincipal("user1")));
        }

        @Test
        void teamSport_throwsIllegalArgument() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);

            CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
            request.setGameId(1L);
            request.setPlayerId(10L);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.createIndividualParticipant(request, createPrincipal("user1")));
        }
    }

    @Nested
    class CreateTeamInstance {

        @Test
        void createsTeam() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(teamInstanceRepository.save(any(TeamInstance.class))).thenAnswer(inv -> {
                TeamInstance ti = inv.getArgument(0);
                ti.setId(100L);
                return ti;
            });

            CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
            request.setGameId(1L);
            request.setName("Team A");

            TeamInstance result = service.createTeamInstance(request, createPrincipal("user1"));

            assertNotNull(result);
            assertEquals("Team A", result.getName());
            verify(participantMetadataService).createTeamMetadata(result);
        }

        @Test
        void authorizationCheck_passesTeamInstanceEnricher() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, "organizer1");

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

            service.createTeamInstance(request, createPrincipal("user1"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
            request.setGameId(1L);
            request.setName("Team A");

            assertThrows(
                    AccessDeniedException.class, () -> service.createTeamInstance(request, createPrincipal("user1")));
        }
    }

    @Nested
    class CreateTeamInstances {

        @Test
        void emptyList_returnsEmpty() {
            List<TeamInstance> result = service.createTeamInstances(List.of(), createPrincipal("user1"));

            assertTrue(result.isEmpty());
        }

        @Test
        void createsAll() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            stubOwnershipResolve(1L, "organizer1");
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

            List<TeamInstance> result = service.createTeamInstances(List.of(req1, req2), createPrincipal("user1"));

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
                    () -> service.createTeamInstances(List.of(req1, req2), createPrincipal("user1")));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            CreateTeamInstanceRequest req = new CreateTeamInstanceRequest();
            req.setGameId(1L);
            req.setName("Team A");

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.createTeamInstances(List.of(req), createPrincipal("user1")));
        }
    }

    @Nested
    class UpdateTeamInstances {

        @Test
        void updatesAll() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti1 = createTeamInstance(10L, game);
            TeamInstance ti2 = createTeamInstance(11L, game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L, 11L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1, ti2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(teamInstanceRepository.saveAll(any())).thenAnswer(inv -> List.copyOf(inv.getArgument(0)));

            UpdateTeamInstanceRequest req1 = new UpdateTeamInstanceRequest();
            req1.setId(10L);
            req1.setName(ArgumentValue.ofNullable("New Name 1"));
            req1.setDescription(ArgumentValue.omitted());
            req1.setPlayerIds(ArgumentValue.omitted());
            req1.setMetadata(ArgumentValue.omitted());
            UpdateTeamInstanceRequest req2 = new UpdateTeamInstanceRequest();
            req2.setId(11L);
            req2.setName(ArgumentValue.ofNullable("New Name 2"));
            req2.setDescription(ArgumentValue.omitted());
            req2.setPlayerIds(ArgumentValue.omitted());
            req2.setMetadata(ArgumentValue.omitted());

            List<TeamInstance> result = service.updateTeamInstances(List.of(req1, req2), createPrincipal("organizer1"));

            assertEquals(2, result.size());
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti1 = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithGameByIdIn(eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateTeamInstanceRequest req = new UpdateTeamInstanceRequest();
            req.setId(10L);
            req.setName(ArgumentValue.omitted());
            req.setDescription(ArgumentValue.omitted());
            req.setPlayerIds(ArgumentValue.omitted());
            req.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateTeamInstances(List.of(req), createPrincipal("user1")));
        }
    }

    @Nested
    class UpdateIndividualParticipant {

        @Test
        void updates() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameById(100L))
                    .thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            IndividualParticipant result = service.updateIndividualParticipant(request, createPrincipal("user1"));

            assertNotNull(result);
            assertEquals(100L, result.getId());
        }

        @Test
        void authorizationCheck_passesEnricher() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameById(100L))
                    .thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            service.updateIndividualParticipant(request, createPrincipal("user1"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
            assertTrue(attrs.containsKey("game_visibility"));
            assertTrue(attrs.containsKey("participant_user_id"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameById(100L))
                    .thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(100L);
            request.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipant(request, createPrincipal("user1")));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(individualParticipantRepository.findWithPlayerAndGameById(999L))
                    .thenReturn(Optional.empty());

            UpdateIndividualParticipantRequest request = new UpdateIndividualParticipantRequest();
            request.setId(999L);
            request.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> service.updateIndividualParticipant(request, createPrincipal("user1")));
        }
    }

    @Nested
    class UpdateIndividualParticipants {

        @Test
        void updatesAll() {
            Game game = createGame(1L, "organizer1");
            Player player1 = createPlayer(10L, "player-user-1");
            Player player2 = createPlayer(11L, "player-user-2");
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, player1);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, player2);
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(
                            eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest req1 = new UpdateIndividualParticipantRequest();
            req1.setId(100L);
            req1.setMetadata(ArgumentValue.omitted());
            UpdateIndividualParticipantRequest req2 = new UpdateIndividualParticipantRequest();
            req2.setId(101L);
            req2.setMetadata(ArgumentValue.omitted());

            List<IndividualParticipant> result =
                    service.updateIndividualParticipants(List.of(req1, req2), createPrincipal("user1"));

            assertEquals(2, result.size());
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateIndividualParticipantRequest req = new UpdateIndividualParticipantRequest();
            req.setId(100L);
            req.setMetadata(ArgumentValue.omitted());

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateIndividualParticipants(List.of(req), createPrincipal("user1")));
        }
    }

    @Nested
    class DeleteIndividualParticipant {

        @Test
        void deletes() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameById(100L))
                    .thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(100L, createPrincipal("user1"));

            assertTrue(result.isPresent());
            verify(individualParticipantRepository).delete(ip);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameById(100L))
                    .thenReturn(Optional.of(ip));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipant(100L, createPrincipal("user1")));
        }

        @Test
        void notFound_returnsEmpty() {
            when(individualParticipantRepository.findWithPlayerAndGameById(999L))
                    .thenReturn(Optional.empty());

            Optional<IndividualParticipant> result =
                    service.deleteIndividualParticipant(999L, createPrincipal("user1"));

            assertTrue(result.isEmpty());
            verify(individualParticipantRepository, never()).delete(any());
        }
    }

    @Nested
    class DeleteIndividualParticipants {

        @Test
        void deletesAll() {
            Game game = createGame(1L, "organizer1");
            Player player1 = createPlayer(10L, "player-user-1");
            Player player2 = createPlayer(11L, "player-user-2");
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, player1);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, player2);
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(
                            eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(100L, 101L), createPrincipal("user1"));

            assertEquals(2, result.size());
            verify(individualParticipantRepository).deleteAll(List.of(ip1, ip2));
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            Player player = createPlayer(10L, "player-user-1");
            IndividualParticipant ip = createIndividualParticipant(100L, game, player);
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(eq(Set.of(100L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteIndividualParticipants(Set.of(100L), createPrincipal("user1")));
        }

        @Test
        void endsLivestreamsForAllPlayers() {
            Game game = createGame(1L, "organizer1");
            Player player1 = createPlayer(10L, "player-user-1");
            Player player2 = createPlayer(11L, "player-user-2");
            IndividualParticipant ip1 = createIndividualParticipant(100L, game, player1);
            IndividualParticipant ip2 = createIndividualParticipant(101L, game, player2);
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(
                            eq(Set.of(100L, 101L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ip1, ip2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteIndividualParticipants(Set.of(100L, 101L), createPrincipal("user1"));

            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-1"), eq(1L), any(PlaygroundPrincipal.class));
            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-2"), eq(1L), any(PlaygroundPrincipal.class));
        }

        @Test
        void notFound_returnsEmpty() {
            when(individualParticipantRepository.findWithPlayerAndGameByIdIn(eq(Set.of(999L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));

            List<IndividualParticipant> result =
                    service.deleteIndividualParticipants(Set.of(999L), createPrincipal("user1"));

            assertTrue(result.isEmpty());
        }
    }

    @Nested
    class DeleteTeamInstance {

        @Test
        void deletes() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<TeamInstance> result = service.deleteTeamInstance(10L, createPrincipal("user1"));

            assertTrue(result.isPresent());
            verify(teamInstanceRepository).deleteById(10L);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> service.deleteTeamInstance(10L, createPrincipal("user1")));
        }

        @Test
        void notFound_returnsEmpty() {
            when(teamInstanceRepository.findWithPlayersAndUsersById(999L)).thenReturn(Optional.empty());

            Optional<TeamInstance> result = service.deleteTeamInstance(999L, createPrincipal("user1"));

            assertTrue(result.isEmpty());
            verify(teamInstanceRepository, never()).deleteById(any());
        }

        @Test
        void endsLivestreamsForPlayersInTeam() {
            Game game = createGame(1L, "organizer1");
            Player player1 = createPlayer(10L, "player-user-1");
            Player player2 = createPlayer(11L, "player-user-2");
            TeamInstance ti = createTeamInstance(20L, game);
            ti.setPlayers(new HashSet<>(Set.of(player1, player2)));
            when(teamInstanceRepository.findWithPlayersAndUsersById(20L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstance(20L, createPrincipal("user1"));

            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-1"), eq(1L), any(PlaygroundPrincipal.class));
            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-2"), eq(1L), any(PlaygroundPrincipal.class));
        }

        @Test
        void doesNotEndLivestreamForPlayersWithoutUser() {
            Game game = createGame(1L, "organizer1");
            Player playerWithoutUser = new Player();
            playerWithoutUser.setId(10L);
            playerWithoutUser.setPlaygroundUser(null);
            TeamInstance ti = createTeamInstance(20L, game);
            ti.setPlayers(new HashSet<>(Set.of(playerWithoutUser)));
            when(teamInstanceRepository.findWithPlayersAndUsersById(20L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstance(20L, createPrincipal("user1"));

            verify(livestreamService, never()).endLivestreamByUserAndGame(any(), any(), any());
        }
    }

    @Nested
    class DeleteTeamInstances {

        @Test
        void deletesAll() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti1 = createTeamInstance(10L, game);
            TeamInstance ti2 = createTeamInstance(11L, game);
            when(teamInstanceRepository.findWithGameAndPlayersAndUsersByIdIn(eq(Set.of(10L, 11L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1, ti2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<TeamInstance> result = service.deleteTeamInstances(Set.of(10L, 11L), createPrincipal("user1"));

            assertEquals(2, result.size());
            verify(teamInstanceRepository).deleteAllById(Set.of(10L, 11L));
        }

        @Test
        void batchDenied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithGameAndPlayersAndUsersByIdIn(eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteTeamInstances(Set.of(10L), createPrincipal("user1")));
        }

        @Test
        void endsLivestreamsForAllPlayersInDeletedTeams() {
            Game game = createGame(1L, "organizer1");
            Player player1 = createPlayer(10L, "player-user-1");
            Player player2 = createPlayer(11L, "player-user-2");
            TeamInstance ti1 = createTeamInstance(20L, game);
            ti1.setPlayers(new HashSet<>(Set.of(player1)));
            TeamInstance ti2 = createTeamInstance(21L, game);
            ti2.setPlayers(new HashSet<>(Set.of(player2)));
            when(teamInstanceRepository.findWithGameAndPlayersAndUsersByIdIn(eq(Set.of(20L, 21L)), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ti1, ti2), p -> ScrollPosition.offset()));
            stubOwnershipResolve(1L, "organizer1");
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteTeamInstances(Set.of(20L, 21L), createPrincipal("user1"));

            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-1"), eq(1L), any(PlaygroundPrincipal.class));
            verify(livestreamService)
                    .endLivestreamByUserAndGame(eq("player-user-2"), eq(1L), any(PlaygroundPrincipal.class));
        }
    }

    @Nested
    class AddPlayerToTeamInstance {

        @Test
        void addsPlayer() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.ADD_PLAYER);
            when(playerRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addPlayerToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(1);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            TeamInstance result = service.addPlayerToTeamInstance(10L, 20L, createPrincipal("user1"));

            assertNotNull(result);
        }

        @Test
        void authorizationCheck_passesAddPlayerAction() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.ADD_PLAYER, true));
            when(playerRepository.existsById(20L)).thenReturn(true);
            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
            when(teamInstanceRepository.addPlayerToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(1);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            service.addPlayerToTeamInstance(10L, 20L, createPrincipal("user1"));

            assertTrue(captor.getValue().getResourceActions().contains(PlaygroundResourceAction.ADD_PLAYER));
            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            assertTrue(attrs.containsKey("game_owner_id"));
            assertTrue(attrs.containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.ADD_PLAYER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.addPlayerToTeamInstance(10L, 20L, createPrincipal("user1")));
        }

        @Test
        void teamFull_throwsIllegalState() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.ADD_PLAYER);
            when(playerRepository.existsById(20L)).thenReturn(true);
            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setFormat(TennisFormat.DOUBLES);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
            when(teamInstanceRepository.addPlayerToTeamInstance(eq(10L), eq(20L), anyInt()))
                    .thenReturn(0);
            when(teamInstanceRepository.existsByIdAndPlayers_Id(10L, 20L)).thenReturn(false);

            assertThrows(
                    IllegalStateException.class,
                    () -> service.addPlayerToTeamInstance(10L, 20L, createPrincipal("user1")));
        }
    }

    @Nested
    class RemovePlayerFromTeamInstance {

        @Test
        void removesPlayer() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_PLAYER);
            when(teamInstanceRepository.findById(10L)).thenReturn(Optional.of(ti));

            TeamInstance result = service.removePlayerFromTeamInstance(10L, 20L, createPrincipal("user1"));

            assertNotNull(result);
            verify(teamInstanceRepository).removePlayerFromTeamInstance(10L, 20L);
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            TeamInstance ti = createTeamInstance(10L, game);
            when(teamInstanceRepository.findWithLockAndPlayersAndUsersById(10L)).thenReturn(Optional.of(ti));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.REMOVE_PLAYER);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.removePlayerFromTeamInstance(10L, 20L, createPrincipal("user1")));
        }
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private Game createGame(Long id, String createdBy) {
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

    private Player createPlayer(Long id, String userId) {
        Player player = new Player();
        player.setId(id);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        player.setPlaygroundUser(user);
        return player;
    }

    private TeamInstance createTeamInstance(Long id, Game game) {
        TeamInstance ti = new TeamInstance();
        ti.setId(id);
        ti.setGame(game);
        ti.setName("Team " + id);
        ti.setPlayers(new HashSet<>());
        return ti;
    }

    private IndividualParticipant createIndividualParticipant(Long id, Game game, Player player) {
        IndividualParticipant ip = new IndividualParticipant();
        ip.setId(id);
        ip.setGame(game);
        ip.setPlayer(player);
        return ip;
    }

    private void stubOwnershipResolve(Long gameId, String ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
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
