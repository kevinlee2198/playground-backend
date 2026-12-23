package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

class GameMemberServiceImplTest {
    private GameMemberService gameMemberService;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private static final Long OWNER_1_ID = 1L;
    private static final Long USER_2_ID = 2L;
    private static final Long EDITOR_1_ID = 3L;
    private static final Long NEW_USER_ID = 4L;
    private static final Long OTHER_USER_ID = 5L;
    private static final Long STRANGER_ID = 6L;
    private static final Long USER_1_ID = 1L;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameMemberService = new GameMemberServiceImpl(
                gameMemberRepository,
                gameRepository,
                playgroundUserRepository,
                permissionService,
                gameOwnershipResolver,
                gameWriteGate,
                gameEventPublisher);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
    }

    @Nested
    class LocksAndGameUpdates {

        private Game game;

        @BeforeEach
        void allowEverything() {
            game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            when(permissionService.hasPermission(
                            any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                    .thenReturn(Map.of(
                            PlaygroundResourceAction.ADD_EDITOR,
                            true,
                            PlaygroundResourceAction.REMOVE_EDITOR,
                            true,
                            PlaygroundResourceAction.TRANSFER_OWNERSHIP,
                            true));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.findById(NEW_USER_ID)).thenReturn(Optional.of(new PlaygroundUser()));
            stubMember(OWNER_1_ID, GameRole.OWNER);
            stubMember(EDITOR_1_ID, GameRole.EDITOR);
        }

        @Test
        void addEditor_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.addEditor(1L, NEW_USER_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void removeEditor_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.removeEditor(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void transferOwnership_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.transferOwnership(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void transferOwnership_toTheOwner_changesNothing_andPushesNothing() {
            GameMember result =
                    gameMemberService.transferOwnership(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.OWNER, result.getRole());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void refusedChanges_pushNothing() {
            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.addEditor(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID)));
            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.removeEditor(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID)));

            verifyNoInteractions(gameEventPublisher);
        }

        private void stubMember(Long userId, GameRole role) {
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, userId))
                    .thenReturn(Optional.of(createMember(game, userId, role)));
        }

        private void verifyLocksBeforeReads() {
            InOrder order = inOrder(gameWriteGate, gameRepository, gameOwnershipResolver, gameMemberRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameOwnershipResolver).resolve(1L);
            order.verify(gameMemberRepository, atLeastOnce()).findByGame_IdAndUser_Id(any(), any());
            verify(gameRepository, never()).findById(any());
        }
    }

    @Nested
    class AddEditor {

        @Test
        void happyPath_createsEditorMember() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.ADD_EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.empty());
            PlaygroundUser user = new PlaygroundUser();
            when(playgroundUserRepository.findById(USER_2_ID)).thenReturn(Optional.of(user));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.addEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.EDITOR, result.getRole());
            assertEquals(game, result.getGame());
            verify(gameMemberRepository).save(any(GameMember.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.addEditor(999L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
        }

        @Test
        void userAlreadyHasRole_throwsIllegalStateException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.ADD_EDITOR);

            GameMember existing = createMember(game, USER_2_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.of(existing));

            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.addEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
            verify(gameMemberRepository, never()).save(any());
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionDenied(PlaygroundResourceAction.ADD_EDITOR);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameMemberService.addEditor(1L, USER_2_ID, TestConstants.principal(OTHER_USER_ID)));
        }
    }

    @Nested
    class RemoveEditor {

        @Test
        void happyPath_deletesEditorMember() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);

            GameMember editor = createMember(game, USER_2_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.of(editor));

            GameMember result = gameMemberService.removeEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.EDITOR, result.getRole());
            verify(gameMemberRepository).delete(editor);
        }

        @Test
        void memberNotFound_throwsResourceNotFoundException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.removeEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
            verify(gameMemberRepository, never()).delete(any(GameMember.class));
        }

        @Test
        void attemptToRemoveOwner_throwsIllegalStateException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);

            GameMember owner = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, OWNER_1_ID)).thenReturn(Optional.of(owner));

            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.removeEditor(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID)));
            verify(gameMemberRepository, never()).delete(any(GameMember.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.removeEditor(999L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
        }
    }

    @Nested
    class TransferOwnership {

        @Test
        void happyPath_currentOwnerDemotedAndTargetPromoted() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, OWNER_1_ID))
                    .thenReturn(Optional.of(currentOwnerMember));

            GameMember targetMember = createMember(game, USER_2_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.of(targetMember));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.transferOwnership(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.EDITOR, currentOwnerMember.getRole());
            assertEquals(GameRole.OWNER, result.getRole());
        }

        @Test
        void targetIsExistingEditor_promotesToOwner() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, OWNER_1_ID))
                    .thenReturn(Optional.of(currentOwnerMember));

            GameMember editorMember = createMember(game, EDITOR_1_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, EDITOR_1_ID)).thenReturn(Optional.of(editorMember));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result =
                    gameMemberService.transferOwnership(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.OWNER, result.getRole());
            assertEquals(GameRole.EDITOR, currentOwnerMember.getRole());
        }

        @Test
        void targetIsNotMember_createsNewOwnerMember() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, OWNER_1_ID))
                    .thenReturn(Optional.of(currentOwnerMember));

            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, NEW_USER_ID)).thenReturn(Optional.empty());
            PlaygroundUser newUser = new PlaygroundUser();
            when(playgroundUserRepository.findById(NEW_USER_ID)).thenReturn(Optional.of(newUser));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result =
                    gameMemberService.transferOwnership(1L, NEW_USER_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.OWNER, result.getRole());
            assertEquals(game, result.getGame());
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.transferOwnership(999L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, OWNER_1_ID);
            stubPermissionDenied(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameMemberService.transferOwnership(1L, USER_2_ID, TestConstants.principal(OTHER_USER_ID)));
        }
    }

    @Nested
    class GetViewerRole {

        @Test
        void returnsOwnerRole_whenUserIsOwner() {
            Game game = createGame(1L, OWNER_1_ID);
            GameMember ownerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, OWNER_1_ID)).thenReturn(Optional.of(ownerMember));

            GameRole result = gameMemberService.getViewerRole(1L, OWNER_1_ID);

            assertEquals(GameRole.OWNER, result);
        }

        @Test
        void returnsEditorRole_whenUserIsEditor() {
            Game game = createGame(1L, OWNER_1_ID);
            GameMember editorMember = createMember(game, EDITOR_1_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, EDITOR_1_ID)).thenReturn(Optional.of(editorMember));

            GameRole result = gameMemberService.getViewerRole(1L, EDITOR_1_ID);

            assertEquals(GameRole.EDITOR, result);
        }

        @Test
        void returnsNull_whenUserHasNoRole() {
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, STRANGER_ID)).thenReturn(Optional.empty());

            GameRole result = gameMemberService.getViewerRole(1L, STRANGER_ID);

            assertNull(result);
        }

        @Test
        void returnsNull_whenUserIdIsNull() {
            GameRole result = gameMemberService.getViewerRole(1L, null);

            assertNull(result);
            verify(gameMemberRepository, never()).findByGame_IdAndUser_Id(any(), any());
        }
    }

    private Game createGame(Long id, Long createdById) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdById);
        return game;
    }

    private GameMember createMember(Game game, Long userId, GameRole role) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        GameMember member = new GameMember();
        member.setGame(game);
        member.setUser(user);
        member.setRole(role);
        return member;
    }

    private void stubOwnershipResolve(Long gameId, Long ownerId) {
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
}
