package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameMemberServiceImplTest {
    private GameMemberService gameMemberService;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private FollowService followService;

    @Mock
    private GameActions gameActions;

    private static final Long OWNER_1_ID = 1L;
    private static final Long USER_2_ID = 2L;
    private static final Long EDITOR_1_ID = 3L;
    private static final Long NEW_USER_ID = 4L;
    private static final Long STRANGER_ID = 6L;
    private static final Long USER_1_ID = 1L;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameMemberService = new GameMemberServiceImpl(
                gameMemberRepository,
                playgroundUserRepository,
                gameWriteGate,
                gameEventPublisher,
                followService,
                gameActions);
    }

    @Nested
    class LocksAndGameUpdates {

        private Game game;

        @BeforeEach
        void allowEverything() {
            game = createGame(1L, OWNER_1_ID);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameMemberRepository.save(any(GameMember.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.findById(NEW_USER_ID)).thenReturn(Optional.of(new PlaygroundUser()));
            stubMember(OWNER_1_ID, GameRole.OWNER);
            stubMember(EDITOR_1_ID, GameRole.EDITOR);
        }

        @Test
        void addEditor_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.addEditor(1L, NEW_USER_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameChanged(1L);
        }

        @Test
        void removeEditor_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.removeEditor(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameChanged(1L);
        }

        @Test
        void transferOwnership_locksTheParentThenTheGameBeforeItReads_andPushesOneGameUpdate() {
            gameMemberService.transferOwnership(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));

            verifyLocksBeforeReads();
            verify(gameEventPublisher).pushGameChanged(1L);
        }

        @Test
        void transferOwnership_toTheOwner_changesNothing_andPushesNothing() {
            GameMember result =
                    gameMemberService.transferOwnership(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.OWNER, result.getRole());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void transferOwnership_ofAGameWithoutAnOwner_makesTheNewOneOnly_andPushes_alsoForTheCaller() {
            Long admin = STRANGER_ID;
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, admin)).thenReturn(Optional.empty());
            when(playgroundUserRepository.findById(admin)).thenReturn(Optional.of(new PlaygroundUser()));

            GameMember result = gameMemberService.transferOwnership(1L, admin, TestConstants.principal(admin));

            assertEquals(GameRole.OWNER, result.getRole());
            verify(gameMemberRepository).save(any());
            verify(gameEventPublisher).pushGameChanged(1L);
        }

        @Test
        void transferOwnership_bySomebodyElseThanTheOwner_leavesOneOwner() {
            GameMember owner = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_Id(1L)).thenReturn(List.of(owner));

            gameMemberService.transferOwnership(1L, EDITOR_1_ID, TestConstants.principal(STRANGER_ID));

            assertEquals(GameRole.EDITOR, owner.getRole());
        }

        @Test
        void addingAnEditorTwice_returnsTheSameMember() {
            GameMember editor = gameMemberService.addEditor(1L, EDITOR_1_ID, TestConstants.principal(OWNER_1_ID));
            GameMember owner = gameMemberService.addEditor(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(EDITOR_1_ID, editor.getUser().getId());
            assertEquals(GameRole.EDITOR, editor.getRole());
            assertEquals(OWNER_1_ID, owner.getUser().getId());
            assertEquals(GameRole.OWNER, owner.getRole());
            verify(gameMemberRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void removingTheOwner_isRefused() {
            assertThrows(
                    WrongStateException.class,
                    () -> gameMemberService.removeEditor(1L, OWNER_1_ID, TestConstants.principal(OWNER_1_ID)));

            verify(gameMemberRepository, never()).delete(any(GameMember.class));
            verifyNoInteractions(gameEventPublisher);
        }

        private void stubMember(Long userId, GameRole role) {
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, userId))
                    .thenReturn(Optional.of(createMember(game, userId, role)));
        }

        private void verifyLocksBeforeReads() {
            InOrder order = inOrder(gameWriteGate, gameActions, gameMemberRepository);
            order.verify(gameWriteGate).lockForWrite(1L);
            order.verify(gameActions)
                    .require(
                            eq(Set.of(GameQuestion.ofGame(1L, GameAction.MANAGE_EDITORS))),
                            lockOf(game),
                            eq(TestConstants.principal(OWNER_1_ID)));
            order.verify(gameMemberRepository, atLeastOnce()).findByGame_IdAndUser_Id(any(), any());
        }
    }

    @Nested
    class AddEditor {

        @Test
        void happyPath_createsEditorMember() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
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
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.addEditor(999L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
        }
    }

    @Nested
    class RemoveEditor {

        @Test
        void happyPath_deletesEditorMember() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            GameMember editor = createMember(game, USER_2_ID, GameRole.EDITOR);
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.of(editor));

            GameMember result = gameMemberService.removeEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID));

            assertEquals(GameRole.EDITOR, result.getRole());
            verify(gameMemberRepository).delete(editor);
        }

        @Test
        void memberNotFound_throwsResourceNotFoundException() {
            Game game = createGame(1L, OWNER_1_ID);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameMemberRepository.findByGame_IdAndUser_Id(1L, USER_2_ID)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.removeEditor(1L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
            verify(gameMemberRepository, never()).delete(any(GameMember.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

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
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_Id(1L)).thenReturn(List.of(currentOwnerMember));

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
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_Id(1L)).thenReturn(List.of(currentOwnerMember));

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
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            GameMember currentOwnerMember = createMember(game, OWNER_1_ID, GameRole.OWNER);
            when(gameMemberRepository.findByGame_Id(1L)).thenReturn(List.of(currentOwnerMember));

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
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameMemberService.transferOwnership(999L, USER_2_ID, TestConstants.principal(OWNER_1_ID)));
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
}
