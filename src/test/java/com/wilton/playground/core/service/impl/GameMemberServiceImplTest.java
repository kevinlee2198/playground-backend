package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameMemberService = new GameMemberServiceImpl(
                gameMemberRepository,
                gameRepository,
                playgroundUserRepository,
                permissionService,
                gameOwnershipResolver);
    }

    @Nested
    class AddEditor {

        @Test
        void happyPath_createsEditorMember() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.ADD_EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "user2")).thenReturn(Optional.empty());
            PlaygroundUser user = new PlaygroundUser();
            when(playgroundUserRepository.findById("user2")).thenReturn(Optional.of(user));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.addEditor(1L, "user2", createPrincipal("owner1"));

            assertEquals(GameRole.EDITOR, result.getRole());
            assertEquals(game, result.getGame());
            verify(gameMemberRepository).save(any(GameMember.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.addEditor(999L, "user2", createPrincipal("owner1")));
        }

        @Test
        void userAlreadyHasRole_throwsIllegalStateException() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.ADD_EDITOR);

            GameMember existing = createMember(game, "user2", GameRole.EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "user2")).thenReturn(Optional.of(existing));

            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.addEditor(1L, "user2", createPrincipal("owner1")));
            verify(gameMemberRepository, never()).save(any());
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionDenied(PlaygroundResourceAction.ADD_EDITOR);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameMemberService.addEditor(1L, "user2", createPrincipal("other")));
        }
    }

    @Nested
    class RemoveEditor {

        @Test
        void happyPath_deletesEditorMember() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);

            GameMember editor = createMember(game, "user2", GameRole.EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "user2")).thenReturn(Optional.of(editor));

            GameMember result = gameMemberService.removeEditor(1L, "user2", createPrincipal("owner1"));

            assertEquals(GameRole.EDITOR, result.getRole());
            verify(gameMemberRepository).delete(editor);
        }

        @Test
        void memberNotFound_throwsResourceNotFoundException() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "user2")).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.removeEditor(1L, "user2", createPrincipal("owner1")));
            verify(gameMemberRepository, never()).delete(any(GameMember.class));
        }

        @Test
        void attemptToRemoveOwner_throwsIllegalStateException() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.REMOVE_EDITOR);

            GameMember owner = createMember(game, "owner1", GameRole.OWNER);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "owner1")).thenReturn(Optional.of(owner));

            assertThrows(
                    IllegalStateException.class,
                    () -> gameMemberService.removeEditor(1L, "owner1", createPrincipal("owner1")));
            verify(gameMemberRepository, never()).delete(any(GameMember.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.removeEditor(999L, "user2", createPrincipal("owner1")));
        }
    }

    @Nested
    class TransferOwnership {

        @Test
        void happyPath_currentOwnerDemotedAndTargetPromoted() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, "owner1", GameRole.OWNER);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "owner1")).thenReturn(Optional.of(currentOwnerMember));

            GameMember targetMember = createMember(game, "user2", GameRole.EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "user2")).thenReturn(Optional.of(targetMember));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.transferOwnership(1L, "user2", createPrincipal("owner1"));

            assertEquals(GameRole.EDITOR, currentOwnerMember.getRole());
            assertEquals(GameRole.OWNER, result.getRole());
        }

        @Test
        void targetIsExistingEditor_promotesToOwner() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, "owner1", GameRole.OWNER);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "owner1")).thenReturn(Optional.of(currentOwnerMember));

            GameMember editorMember = createMember(game, "editor1", GameRole.EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "editor1")).thenReturn(Optional.of(editorMember));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.transferOwnership(1L, "editor1", createPrincipal("owner1"));

            assertEquals(GameRole.OWNER, result.getRole());
            assertEquals(GameRole.EDITOR, currentOwnerMember.getRole());
        }

        @Test
        void targetIsNotMember_createsNewOwnerMember() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionAllowed(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            GameMember currentOwnerMember = createMember(game, "owner1", GameRole.OWNER);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "owner1")).thenReturn(Optional.of(currentOwnerMember));

            when(gameMemberRepository.findByGameIdAndUserId(1L, "newuser")).thenReturn(Optional.empty());
            PlaygroundUser newUser = new PlaygroundUser();
            when(playgroundUserRepository.findById("newuser")).thenReturn(Optional.of(newUser));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMember result = gameMemberService.transferOwnership(1L, "newuser", createPrincipal("owner1"));

            assertEquals(GameRole.OWNER, result.getRole());
            assertEquals(game, result.getGame());
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.transferOwnership(999L, "user2", createPrincipal("owner1")));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "owner1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "owner1");
            stubPermissionDenied(PlaygroundResourceAction.TRANSFER_OWNERSHIP);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameMemberService.transferOwnership(1L, "user2", createPrincipal("other")));
        }
    }

    @Nested
    class GetViewerRole {

        @Test
        void returnsOwnerRole_whenUserIsOwner() {
            Game game = createGame(1L, "owner1");
            GameMember ownerMember = createMember(game, "owner1", GameRole.OWNER);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "owner1")).thenReturn(Optional.of(ownerMember));

            GameRole result = gameMemberService.getViewerRole(1L, "owner1");

            assertEquals(GameRole.OWNER, result);
        }

        @Test
        void returnsEditorRole_whenUserIsEditor() {
            Game game = createGame(1L, "owner1");
            GameMember editorMember = createMember(game, "editor1", GameRole.EDITOR);
            when(gameMemberRepository.findByGameIdAndUserId(1L, "editor1")).thenReturn(Optional.of(editorMember));

            GameRole result = gameMemberService.getViewerRole(1L, "editor1");

            assertEquals(GameRole.EDITOR, result);
        }

        @Test
        void returnsNull_whenUserHasNoRole() {
            when(gameMemberRepository.findByGameIdAndUserId(1L, "stranger")).thenReturn(Optional.empty());

            GameRole result = gameMemberService.getViewerRole(1L, "stranger");

            assertNull(result);
        }

        @Test
        void returnsNull_whenUserIdIsNull() {
            GameRole result = gameMemberService.getViewerRole(1L, null);

            assertNull(result);
            verify(gameMemberRepository, never()).findByGameIdAndUserId(any(), any());
        }
    }

    @Nested
    class GetMembersByGameIds {

        @Test
        void returnsCorrectRolesForMultipleGames() {
            Game game1 = createGame(1L, "owner1");
            game1.setId(1L);
            Game game2 = createGame(2L, "owner1");
            game2.setId(2L);

            GameMember member1 = createMember(game1, "user1", GameRole.OWNER);
            GameMember member2 = createMember(game2, "user1", GameRole.EDITOR);

            when(gameMemberRepository.findByGameIdInAndUserId(eq(Set.of(1L, 2L)), eq("user1"), any(), any(), any()))
                    .thenReturn(Window.from(List.of(member1, member2), p -> ScrollPosition.offset()));

            Map<Long, GameRole> result = gameMemberService.getMembersByGameIds(Set.of(1L, 2L), "user1");

            assertEquals(2, result.size());
            assertEquals(GameRole.OWNER, result.get(1L));
            assertEquals(GameRole.EDITOR, result.get(2L));
        }

        @Test
        void returnsEmptyMap_whenNoMembershipsFound() {
            when(gameMemberRepository.findByGameIdInAndUserId(eq(Set.of(1L, 2L)), eq("user1"), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));

            Map<Long, GameRole> result = gameMemberService.getMembersByGameIds(Set.of(1L, 2L), "user1");

            assertEquals(0, result.size());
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

    private GameMember createMember(Game game, String userId, GameRole role) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        GameMember member = new GameMember();
        member.setGame(game);
        member.setUser(user);
        member.setRole(role);
        return member;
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
}
