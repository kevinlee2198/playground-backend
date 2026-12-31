package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PersonService;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class GameInvitationServiceImplTest {

    private static final Long GAME_ID = 10L;
    private static final Long OWNER_ID = 1L;
    private static final Long ANN_ID = 2L;
    private static final Long BEN_ID = 3L;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PersonService personService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private FollowService followService;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameAnswers gameAnswers;

    private final PlaygroundPrincipal owner = TestConstants.principal(OWNER_ID);
    private final Game game = new Game();

    private GameInvitationService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameInvitationServiceImpl(
                gameAthleteRepository,
                playgroundUserRepository,
                personService,
                gameOwnershipResolver,
                followService,
                applicationEventPublisher,
                gameWriteGate,
                gameEventPublisher,
                gameActions,
                gameAnswers);

        game.setId(GAME_ID);
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(game)));
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(playgroundUserRepository.existsById(anyLong())).thenReturn(true);
        when(personService.getOwnPersons(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> userIds = invocation.getArgument(0);
            return userIds.stream().map(Person::ofAccount).toList();
        });
    }

    @Nested
    class SendInvitations {

        @Test
        void tellsEachPersonOnce_andTheOpenPagesOnceForAllOfThem() {
            List<Long> notInvited = service.sendInvitations(GAME_ID, List.of(ANN_ID, BEN_ID, ANN_ID), owner);

            assertThat(notInvited).isEmpty();
            ArgumentCaptor<GameInvitationNotificationEvent> events =
                    ArgumentCaptor.forClass(GameInvitationNotificationEvent.class);
            verify(applicationEventPublisher, times(2)).publishEvent(events.capture());
            assertThat(events.getAllValues())
                    .extracting(GameInvitationNotificationEvent::recipientId)
                    .containsExactly(ANN_ID, BEN_ID);
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void ofNobodyNew_writesNothing_andTellsNobody() {
            List<GameAthlete> places = List.of(place(ANN_ID));
            when(gameAthleteRepository.findByGame_IdOrderByIdAsc(GAME_ID)).thenReturn(places);

            assertThat(service.sendInvitations(GAME_ID, List.of(ANN_ID, OWNER_ID), owner))
                    .containsExactly(OWNER_ID);

            verify(gameAthleteRepository, never()).saveAll(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void asksForTheRightBehindTheLock_beforeAnythingIsWritten() {
            service.sendInvitations(GAME_ID, List.of(ANN_ID), owner);

            InOrder order = inOrder(gameWriteGate, gameActions, gameAthleteRepository);
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameActions)
                    .require(eq(Set.of(GameQuestion.ofGame(GAME_ID, GameAction.INVITE))), lockOf(game), eq(owner));
            order.verify(gameAthleteRepository).saveAll(any());
        }

        @Test
        void toAGameThatIsGone_isNotFound() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.sendInvitations(GAME_ID, List.of(ANN_ID), owner))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void toAReadOnlyGame_writesNothing() {
            doThrow(new GameReadOnlyException()).when(gameActions).require(anySet(), any(), any());

            assertThatThrownBy(() -> service.sendInvitations(GAME_ID, List.of(ANN_ID), owner))
                    .isInstanceOf(GameReadOnlyException.class);

            verify(gameAthleteRepository, never()).saveAll(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class WithdrawInvitations {

        @Test
        void takesThePlacesAway_andTellsOnlyTheOpenPages() {
            List<GameAthlete> places = List.of(place(ANN_ID), place(BEN_ID));
            when(gameAthleteRepository.findByGame_IdAndIdIn(GAME_ID, Set.of(20L, 30L)))
                    .thenReturn(places);

            service.withdrawInvitations(GAME_ID, Set.of(20L, 30L), owner);

            verify(gameAthleteRepository).deleteAll(places);
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void withOneOfThemOnASide_takesNobodysPlace() {
            GameSide side = new GameSide();
            side.setGame(game);
            GameAthlete playing = new GameAthlete(side, Person.ofAccount(BEN_ID));
            playing.sayIn();
            List<GameAthlete> places = List.of(place(ANN_ID), playing);
            when(gameAthleteRepository.findByGame_IdAndIdIn(GAME_ID, Set.of(20L, 30L)))
                    .thenReturn(places);

            assertThatThrownBy(() -> service.withdrawInvitations(GAME_ID, Set.of(20L, 30L), owner))
                    .isInstanceOf(WrongStateException.class);

            verify(gameAthleteRepository, never()).deleteAll(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void ofPeopleWhoAreNotInTheGame_isDoneAlready() {
            service.withdrawInvitations(GAME_ID, Set.of(20L), owner);

            verifyNoInteractions(gameEventPublisher);
        }
    }

    private GameAthlete place(Long userId) {
        return GameAthlete.invited(game, Person.ofAccount(userId), TestConstants.playgroundUser1());
    }
}
